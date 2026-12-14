package com.example.hrms.payroll.service;

import com.example.hrms.domain.Employee;
import com.example.hrms.payroll.domain.Payroll;
import com.example.hrms.payroll.repo.PayrollRepository;
import com.example.hrms.repo.EmployeeRepository;
import com.example.hrms.report.service.ReportService;
import com.example.hrms.tenant.domain.Tenant;
import com.example.hrms.tenant.repo.TenantRepository;
import com.itextpdf.html2pdf.HtmlConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Payslip / bank-transfer PDF generation (Mar-12 payroll UI).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PayslipService {

    private final PayrollRepository payrollRepo;
    private final ReportService reportService;
    private final TenantRepository tenantRepo;
    private final EmployeeRepository employeeRepo;

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("MMMM yyyy");
    private static final String BANK_TABLE_HEADER =
            "<th>Sr. No.</th><th>Emp Name</th><th>Emp ID</th><th>Bank Name</th>"
                    + "<th>Account Number</th><th>IFSC Code</th><th>Branch</th><th>Amount</th>";

    public byte[] generatePayslip(Long payrollId, String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            throw new IllegalArgumentException("Tenant context not set");
        }
        Payroll payroll = payrollRepo.findById(payrollId)
                .orElseThrow(() -> new IllegalArgumentException("Payroll not found"));
        if (!tenantId.equals(payroll.getTenantId())) {
            throw new IllegalArgumentException("Access denied: Tenant mismatch");
        }
        Map<String, Object> payslipData = reportService.getPayslip(
                tenantId, payroll.getEmpId(), payroll.getYear(), payroll.getMonth());
        if (payslipData == null) {
            throw new IllegalArgumentException("Payslip data not found");
        }
        Tenant tenant = tenantRepo.findById(tenantId).orElse(null);
        return writePdf(wrapPayslipInHtml(buildPayslipHtml(payslipData, tenant)));
    }

    public byte[] generateCombinedPayslips(List<Long> payrollIds, String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            throw new IllegalArgumentException("Tenant context not set");
        }
        if (payrollIds == null || payrollIds.isEmpty()) {
            throw new IllegalArgumentException("No payroll IDs provided");
        }
        Tenant tenant = tenantRepo.findById(tenantId).orElse(null);
        StringBuilder combinedHtml = new StringBuilder();
        combinedHtml.append(documentHead(true));
        int ok = 0;
        for (Long payrollId : payrollIds) {
            try {
                Payroll payroll = payrollRepo.findById(payrollId).orElse(null);
                if (payroll == null || !tenantId.equals(payroll.getTenantId())) {
                    continue;
                }
                Map<String, Object> payslipData = reportService.getPayslip(
                        tenantId, payroll.getEmpId(), payroll.getYear(), payroll.getMonth());
                if (payslipData == null) {
                    continue;
                }
                combinedHtml.append("<div class=\"payslip-page\">")
                        .append(buildPayslipHtml(payslipData, tenant))
                        .append("</div>");
                ok++;
            } catch (Exception e) {
                log.warn("Error generating payslip for payroll ID {}: {}", payrollId, e.getMessage());
            }
        }
        if (ok == 0) {
            throw new IllegalArgumentException("No valid payrolls found for the given IDs");
        }
        combinedHtml.append("</body></html>");
        log.info("Successfully generated combined payslip PDF for {} payroll(s)", ok);
        return writePdf(combinedHtml.toString());
    }

    public byte[] generateBankTransferPdf(List<Long> payrollIds, String tenantId, String amountType,
                                          List<String> banksOnSeparatePages) {
        if (payrollIds == null || payrollIds.isEmpty()) {
            throw new IllegalArgumentException("No payroll IDs provided");
        }
        boolean useGross = "GROSS".equalsIgnoreCase(amountType);
        List<Payroll> payrolls = new ArrayList<>();
        for (Long id : payrollIds) {
            payrollRepo.findById(id).ifPresent(p -> {
                if (tenantId.equals(p.getTenantId())) {
                    payrolls.add(p);
                }
            });
        }
        if (payrolls.isEmpty()) {
            throw new IllegalArgumentException("No valid payrolls found for the given IDs");
        }
        if (banksOnSeparatePages != null && !banksOnSeparatePages.isEmpty()) {
            return generateBankTransferPdfSelectiveBanks(payrolls, tenantId, useGross, banksOnSeparatePages);
        }
        StringBuilder rows = new StringBuilder();
        int sr = 1;
        for (Payroll p : payrolls) {
            appendBankTransferRow(rows, sr++, p, tenantId, useGross);
        }
        String html = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><style>"
                + "body{font-family:Helvetica,Arial,sans-serif;padding:20px;}"
                + "h2{text-align:center;margin-bottom:16px;}"
                + "table{border-collapse:collapse;width:100%;}"
                + "th,td{border:1px solid #333;padding:8px;text-align:left;}"
                + "th{background:#eee;} .amount{text-align:right;}"
                + "</style></head><body><h2>Employee Bank Details Format</h2>"
                + "<table><thead><tr>" + BANK_TABLE_HEADER + "</tr></thead><tbody>"
                + rows + "</tbody></table></body></html>";
        return writePdf(html);
    }

    private byte[] generateBankTransferPdfSelectiveBanks(List<Payroll> payrolls, String tenantId,
                                                         boolean useGross, List<String> banksOnSeparatePages) {
        TreeMap<String, List<Payroll>> byBank = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Payroll p : payrolls) {
            Employee emp = employeeRepo.findByTenantIdAndEmpCode(tenantId, p.getEmpId()).orElse(null);
            String bankName = emp != null && emp.getBankName() != null && !emp.getBankName().trim().isEmpty()
                    ? emp.getBankName().trim() : "Other";
            byBank.computeIfAbsent(bankName, k -> new ArrayList<>()).add(p);
        }
        Set<String> separateSet = banksOnSeparatePages.stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> "(Unspecified)".equals(s) ? "Other" : s)
                .collect(Collectors.toSet());

        StringBuilder body = new StringBuilder();
        boolean first = true;
        for (String bank : banksOnSeparatePages) {
            String trimmed = bank != null ? bank.trim() : "";
            if (trimmed.isEmpty()) continue;
            String lookup = "(Unspecified)".equals(trimmed) ? "Other" : trimmed;
            String key = byBank.keySet().stream()
                    .filter(k -> k.equalsIgnoreCase(lookup))
                    .findFirst().orElse(null);
            if (key == null) continue;
            List<Payroll> list = byBank.get(key);
            if (list == null || list.isEmpty()) continue;
            String pageBreak = first ? "" : " style=\"page-break-before:always;\"";
            first = false;
            body.append("<div class=\"bank-group\"").append(pageBreak).append(">");
            body.append("<h3>").append(escapeHtml(key)).append("</h3>");
            body.append(buildBankTableRows(list, tenantId, useGross));
            body.append("</div>");
        }
        List<Payroll> remaining = new ArrayList<>();
        for (Map.Entry<String, List<Payroll>> entry : byBank.entrySet()) {
            boolean onSeparate = separateSet.stream().anyMatch(s -> s.equalsIgnoreCase(entry.getKey()));
            if (!onSeparate) {
                remaining.addAll(entry.getValue());
            }
        }
        if (!remaining.isEmpty()) {
            String pageBreak = first ? "" : " style=\"page-break-before:always;\"";
            body.append("<div class=\"bank-group\"").append(pageBreak).append(">");
            body.append("<h3>Remaining</h3>");
            body.append(buildBankTableRows(remaining, tenantId, useGross));
            body.append("</div>");
        }
        String html = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><style>"
                + "body{font-family:Helvetica,Arial,sans-serif;padding:20px;}"
                + "h2{text-align:center;margin-bottom:16px;}"
                + ".bank-group{margin-bottom:24px;} .bank-group h3{margin:12px 0 8px 0;font-size:16px;}"
                + "table{border-collapse:collapse;width:100%;}"
                + "th,td{border:1px solid #333;padding:8px;text-align:left;}"
                + "th{background:#eee;} .amount{text-align:right;}"
                + "</style></head><body><h2>Employee Bank Details Format</h2>"
                + body + "</body></html>";
        return writePdf(html);
    }

    private StringBuilder buildBankTableRows(List<Payroll> list, String tenantId, boolean useGross) {
        StringBuilder rows = new StringBuilder();
        int sr = 1;
        for (Payroll p : list) {
            appendBankTransferRow(rows, sr++, p, tenantId, useGross);
        }
        return new StringBuilder("<table><thead><tr>")
                .append(BANK_TABLE_HEADER)
                .append("</tr></thead><tbody>")
                .append(rows)
                .append("</tbody></table>");
    }

    private void appendBankTransferRow(StringBuilder rows, int sr, Payroll p, String tenantId, boolean useGross) {
        Employee emp = employeeRepo.findByTenantIdAndEmpCode(tenantId, p.getEmpId()).orElse(null);
        String empName = p.getEmpName() != null ? p.getEmpName()
                : (emp != null
                ? (emp.getFirstName() + " " + (emp.getLastName() != null ? emp.getLastName() : "")).trim()
                : p.getEmpId());
        String bankName = emp != null && emp.getBankName() != null ? escapeHtml(emp.getBankName().trim()) : "";
        String accountNumber = emp != null && emp.getBankAccount() != null ? escapeHtml(emp.getBankAccount()) : "";
        String ifsc = emp != null && emp.getIfsc() != null ? escapeHtml(emp.getIfsc()) : "";
        String branchRaw = emp != null
                ? (emp.getBranchName() != null ? emp.getBranchName() : emp.getBankName())
                : null;
        String branch = escapeHtml(branchRaw != null ? branchRaw : "");
        BigDecimal amountVal = useGross ? p.getGrossSalary() : p.getNetSalary();
        String amount = amountVal != null ? String.format("%.2f", amountVal) : "0.00";
        rows.append(String.format(
                "<tr><td>%d</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td>%s</td><td class=\"amount\">%s</td></tr>",
                sr, escapeHtml(empName), escapeHtml(p.getEmpId()), bankName, accountNumber, ifsc, branch, amount));
    }

    private String documentHead(boolean multiPage) {
        return "<!DOCTYPE html>\n<html>\n<head>\n    <meta charset=\"UTF-8\">\n    <style>\n"
                + "        body { font-family: Arial, sans-serif; margin: 0; padding: 20px; color: #333; }\n"
                + (multiPage
                ? "        .payslip-page { page-break-after: always; margin-bottom: 40px; }\n"
                + "        .payslip-page:last-child { page-break-after: auto; }\n"
                : "")
                + "        .header { display: flex; justify-content: space-between; margin-bottom: 20px; border-bottom: 2px solid #0066cc; padding-bottom: 10px; }\n"
                + "        .company-name { font-size: 18px; font-weight: bold; color: #0066cc; }\n"
                + "        .title { text-align: center; font-size: 20px; font-weight: bold; margin: 20px 0; }\n"
                + "        .info-section { display: flex; justify-content: space-between; margin: 20px 0; }\n"
                + "        .info-left, .info-right { width: 300px; }\n"
                + "        .info-row { display: flex; justify-content: space-between; padding: 5px 0; border-bottom: 1px solid #eee; }\n"
                + "        .info-label { font-weight: bold; width: 120px; }\n"
                + "        .info-value { width: 180px; }\n"
                + "        table { width: 100%; border-collapse: collapse; margin: 20px 0; }\n"
                + "        th { background-color: #0066cc; color: white; padding: 10px; text-align: left; }\n"
                + "        td { padding: 8px; border: 1px solid #ddd; }\n"
                + "        .text-right { text-align: right; }\n"
                + "        .earnings-table th { background-color: #28a745; }\n"
                + "        .deductions-table th { background-color: #dc3545; }\n"
                + "        .total-row { font-weight: bold; background-color: #f8f9fa; }\n"
                + "        .net-pay { text-align: center; margin: 30px 0; padding: 20px; background-color: #e7f3ff; border: 2px solid #0066cc; }\n"
                + "        .net-pay-amount { font-size: 24px; font-weight: bold; color: #0066cc; }\n"
                + "        .footer { text-align: center; margin-top: 30px; font-size: 12px; color: #666; }\n"
                + "    </style>\n</head>\n<body>\n";
    }

    private String wrapPayslipInHtml(String payslipContent) {
        return documentHead(false) + payslipContent + "\n</body>\n</html>\n";
    }

    private byte[] writePdf(String html) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            HtmlConverter.convertToPdf(html, baos);
            return baos.toByteArray();
        } catch (Exception e) {
            log.error("Failed to generate PDF", e);
            throw new RuntimeException("Failed to generate PDF: " + e.getMessage(), e);
        }
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    @SuppressWarnings("unchecked")
    private String buildPayslipHtml(Map<String, Object> payslip, Tenant tenant) {
        String monthYear = LocalDate.of((Integer) payslip.get("year"), (Integer) payslip.get("month"), 1)
                .format(MONTH_FORMATTER);
        String companyName = tenant != null && tenant.getName() != null ? tenant.getName() : "Company";
        String companyAddress = tenant != null && tenant.getAddress() != null ? tenant.getAddress() : "";
        BigDecimal basicSalary = getBigDecimal(payslip.get("basicSalary"));
        BigDecimal grossSalary = getBigDecimal(payslip.get("grossSalary"));
        BigDecimal netSalary = getBigDecimal(payslip.get("netSalary"));
        BigDecimal totalDeductions = getBigDecimal(payslip.get("totalDeductions"));

        StringBuilder earningsRows = new StringBuilder();
        Map<String, BigDecimal> earnings = (Map<String, BigDecimal>) payslip.get("earnings");
        if (earnings != null) {
            for (Map.Entry<String, BigDecimal> entry : earnings.entrySet()) {
                if (entry.getValue() == null || entry.getValue().compareTo(BigDecimal.ZERO) <= 0) continue;
                double amount = entry.getValue().doubleValue();
                earningsRows.append(String.format(
                        "<tr>\n    <td>%s</td>\n    <td class=\"text-right\">%.2f</td>\n"
                                + "    <td class=\"text-right\">0.00</td>\n    <td class=\"text-right\">%.2f</td>\n</tr>\n",
                        escapeHtml(String.valueOf(entry.getKey())), amount, amount));
            }
        }

        StringBuilder deductionsRows = new StringBuilder();
        Map<String, BigDecimal> deductions = (Map<String, BigDecimal>) payslip.get("deductions");
        if (deductions != null) {
            for (Map.Entry<String, BigDecimal> entry : deductions.entrySet()) {
                if (entry.getValue() == null || entry.getValue().compareTo(BigDecimal.ZERO) <= 0) continue;
                double amount = entry.getValue().doubleValue();
                deductionsRows.append(String.format(
                        "<tr>\n    <td>%s</td>\n    <td class=\"text-right\">%.2f</td>\n</tr>\n",
                        escapeHtml(String.valueOf(entry.getKey())), amount));
            }
        }

        return String.format("""
                <div class="header">
                    <div>
                        <div class="company-name">%s</div>
                        <div style="font-size: 12px; margin-top: 5px;">%s</div>
                    </div>
                </div>
                <div class="title">Pay Slip for the Month of %s</div>
                <div class="info-section">
                    <div class="info-left">
                        <div class="info-row"><span class="info-label">Emp ID:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">Emp Name:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">Designation:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">Department:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">Bank Account:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">UAN Number:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">ESIC Number:</span><span class="info-value">%s</span></div>
                    </div>
                    <div class="info-right">
                        <div class="info-row"><span class="info-label">Working Days:</span><span class="info-value">%d</span></div>
                        <div class="info-row"><span class="info-label">Present Days:</span><span class="info-value">%d</span></div>
                        <div class="info-row"><span class="info-label">Absent Days:</span><span class="info-value">%d</span></div>
                        <div class="info-row"><span class="info-label">Paid Leave Days:</span><span class="info-value">%d</span></div>
                        <div class="info-row"><span class="info-label">OT Days:</span><span class="info-value">%d</span></div>
                        <div class="info-row"><span class="info-label">OT Hours:</span><span class="info-value">%s</span></div>
                        <div class="info-row"><span class="info-label">Status:</span><span class="info-value">%s</span></div>
                    </div>
                </div>
                <table class="earnings-table">
                    <thead><tr><th>Description</th><th class="text-right">Monthly</th><th class="text-right">Arrear</th><th class="text-right">Total</th></tr></thead>
                    <tbody>
                        <tr><td>Basic Salary</td><td class="text-right">%.2f</td><td class="text-right">0.00</td><td class="text-right">%.2f</td></tr>
                        %s
                        <tr class="total-row"><td><strong>Gross Pay</strong></td><td class="text-right"><strong>%.2f</strong></td><td class="text-right"><strong>0.00</strong></td><td class="text-right"><strong>%.2f</strong></td></tr>
                    </tbody>
                </table>
                <table class="deductions-table">
                    <thead><tr><th>Description</th><th class="text-right">Amount</th></tr></thead>
                    <tbody>
                        %s
                        <tr class="total-row"><td><strong>Gross Deduction</strong></td><td class="text-right"><strong>%.2f</strong></td></tr>
                    </tbody>
                </table>
                <div class="net-pay">
                    <div><strong>Net Pay:</strong></div>
                    <div class="net-pay-amount">₹%.2f</div>
                    <div style="margin-top: 10px; font-size: 14px;">%s</div>
                </div>
                <div class="footer">*** This is system generated document. No signature is required. ***</div>
                """,
                escapeHtml(companyName),
                escapeHtml(companyAddress),
                escapeHtml(monthYear),
                escapeHtml(String.valueOf(payslip.get("empCode"))),
                escapeHtml(String.valueOf(payslip.get("name"))),
                escapeHtml(payslip.get("designation") != null ? String.valueOf(payslip.get("designation")) : "-"),
                escapeHtml(payslip.get("department") != null ? String.valueOf(payslip.get("department")) : "-"),
                escapeHtml(payslip.get("bankAccount") != null ? String.valueOf(payslip.get("bankAccount")) : "-"),
                escapeHtml(payslip.get("uanNumber") != null ? String.valueOf(payslip.get("uanNumber")) : "-"),
                escapeHtml(payslip.get("esicNumber") != null ? String.valueOf(payslip.get("esicNumber")) : "-"),
                payslip.get("totalWorkingDays") != null ? ((Number) payslip.get("totalWorkingDays")).intValue() : 0,
                payslip.get("presentDays") != null ? ((Number) payslip.get("presentDays")).intValue() : 0,
                payslip.get("absentDays") != null ? ((Number) payslip.get("absentDays")).intValue() : 0,
                payslip.get("paidLeaveDays") != null ? ((Number) payslip.get("paidLeaveDays")).intValue() : 0,
                payslip.get("overtimeDays") != null ? ((Number) payslip.get("overtimeDays")).intValue() : 0,
                payslip.get("overtimeHours") != null ? payslip.get("overtimeHours").toString() : "0.00",
                payslip.get("status") != null ? payslip.get("status") : "-",
                basicSalary.doubleValue(),
                basicSalary.doubleValue(),
                earningsRows,
                grossSalary.doubleValue(),
                grossSalary.doubleValue(),
                deductionsRows,
                totalDeductions.doubleValue(),
                netSalary.doubleValue(),
                numberToWords(netSalary));
    }

    private BigDecimal getBigDecimal(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal bd) return bd;
        if (value instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return BigDecimal.ZERO;
    }

    private String numberToWords(BigDecimal amount) {
        long rupees = amount.longValue();
        long paise = amount.remainder(BigDecimal.ONE).multiply(BigDecimal.valueOf(100L)).longValue();
        String rupeesWords = convertToWords(rupees);
        String paiseWords = paise > 0L ? " and " + convertToWords(paise) + " Paise" : "";
        return rupeesWords + " Rupees" + paiseWords + " Only";
    }

    private String convertToWords(long number) {
        if (number == 0L) return "Zero";
        String[] ones = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten",
                "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
        String[] tens = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};
        if (number < 20L) return ones[(int) number];
        if (number < 100L) {
            return tens[(int) (number / 10L)] + (number % 10L != 0L ? " " + ones[(int) (number % 10L)] : "");
        }
        if (number < 1000L) {
            return ones[(int) (number / 100L)] + " Hundred"
                    + (number % 100L != 0L ? " " + convertToWords(number % 100L) : "");
        }
        if (number < 100000L) {
            return convertToWords(number / 1000L) + " Thousand"
                    + (number % 1000L != 0L ? " " + convertToWords(number % 1000L) : "");
        }
        if (number < 10000000L) {
            return convertToWords(number / 100000L) + " Lac"
                    + (number % 100000L != 0L ? " " + convertToWords(number % 100000L) : "");
        }
        return convertToWords(number / 10000000L) + " Crore"
                + (number % 10000000L != 0L ? " " + convertToWords(number % 10000000L) : "");
    }
}
