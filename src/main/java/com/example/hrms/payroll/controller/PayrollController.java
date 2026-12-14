package com.example.hrms.payroll.controller;

import com.example.hrms.payroll.domain.Payroll;
import com.example.hrms.payroll.domain.enums.PaymentMode;
import com.example.hrms.payroll.service.PayrollExcelService;
import com.example.hrms.payroll.service.PayrollService;
import com.example.hrms.payroll.service.PayslipService;
import com.example.hrms.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payroll")
@Slf4j
public class PayrollController {

    private final PayrollService payrollService;
    private final PayrollExcelService payrollExcelService;
    private final PayslipService payslipService;

    public PayrollController(PayrollService payrollService,
                             PayrollExcelService payrollExcelService,
                             PayslipService payslipService) {
        this.payrollService = payrollService;
        this.payrollExcelService = payrollExcelService;
        this.payslipService = payslipService;
    }

    /**
     * Helper to resolve orgId - uses TenantContext if orgId is null/empty/default
     */
    private String resolveOrgId(String orgId) {
        if (orgId == null || orgId.isEmpty() || "ORG001".equals(orgId)) {
            return TenantContext.getTenantId();
        }
        return orgId;
    }

    // ============ PRE-CHECK ============

    /**
     * Check if attendance is available for payroll generation
     */
    @GetMapping("/check-attendance")
    public ResponseEntity<Map<String, Object>> checkAttendanceAvailability(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.checkAttendanceAvailability(resolveOrgId(orgId), year, month));
    }

    // ============ GENERATION ============

    /**
     * Generate payroll for all employees for a month (optional device filter).
     */
    @PostMapping(value = "/generate", produces = "application/json")
    public ResponseEntity<?> generatePayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month,
            @RequestParam(required = false) String deviceCode) {

        ResponseEntity<?> validation = validateMonthYear(year, month);
        if (validation != null) {
            return validation;
        }

        log.info("🎯 Generating payroll orgId={}, year={}, month={}, deviceCode={}",
                orgId, year, month, deviceCode);

        if (orgId == null || orgId.isEmpty()) {
            orgId = TenantContext.getTenantId();
        }

        Map<String, Object> attendanceCheck = payrollService.checkAttendanceAvailability(orgId, year, month);
        if (!(Boolean) attendanceCheck.get("available")) {
            return ResponseEntity.badRequest().body(attendanceCheck);
        }

        Map<String, Object> genResult = payrollService.generateMonthlyPayrollResult(
                orgId, year, month, null, deviceCode);
        @SuppressWarnings("unchecked")
        List<Payroll> payrolls = (List<Payroll>) genResult.getOrDefault("payrolls", List.of());
        int generatedCount = payrolls.size();

        Map<String, Object> result = new HashMap<>(genResult);
        result.put("success", true);
        result.put("count", generatedCount);
        result.put("message", buildGenerateMessage(generatedCount, genResult));
        return ResponseEntity.ok(result);
    }

    /**
     * Generate payroll for a selected set of employees (Mar-12 payroll UI).
     */
    @PostMapping(value = "/generate/batch", produces = "application/json")
    public ResponseEntity<?> generatePayrollBatch(
            @RequestParam(required = false) String orgId,
            @RequestBody Map<String, Object> body) {
        String resolvedOrgId = resolveOrgId(orgId);
        Object yearObj = body != null ? body.get("year") : null;
        Object monthObj = body != null ? body.get("month") : null;
        if (yearObj == null || monthObj == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "year and month are required"));
        }
        int year = ((Number) yearObj).intValue();
        int month = ((Number) monthObj).intValue();
        ResponseEntity<?> validation = validateMonthYear(year, month);
        if (validation != null) {
            return validation;
        }

        List<String> empCodes = new ArrayList<>();
        Object empCodesRaw = body.get("empCodes");
        if (empCodesRaw instanceof List<?> list) {
            for (Object o : list) {
                empCodes.add(o != null ? o.toString().trim() : "");
            }
            empCodes = empCodes.stream().filter(s -> !s.isEmpty()).distinct().toList();
        }
        if (empCodes.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "empCodes is required and must be non-empty"));
        }

        Map<String, Object> genResult = payrollService.generateMonthlyPayrollResult(
                resolvedOrgId, year, month, empCodes, null);
        Map<String, Object> result = new HashMap<>(genResult);
        result.put("success", true);
        result.put("count", genResult.get("generatedCount"));
        result.put("message", buildGenerateMessage(
                ((Number) genResult.getOrDefault("generatedCount", 0)).intValue(), genResult));
        return ResponseEntity.ok(result);
    }

    /**
     * Generate payroll for a single employee
     */
    @PostMapping("/generate/{empId}")
    public ResponseEntity<?> generateEmployeePayroll(
            @RequestParam(required = false) String orgId,
            @PathVariable String empId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        
        String resolvedOrgId = resolveOrgId(orgId);
        
        // Check if attendance is available for this employee
        Map<String, Object> attendanceCheck = payrollService.checkEmployeeAttendance(resolvedOrgId, empId, year, month);
        if (!(Boolean) attendanceCheck.get("available")) {
            return ResponseEntity.badRequest().body(attendanceCheck);
        }
        
        return ResponseEntity.ok(payrollService.generatePayroll(resolvedOrgId, empId, year, month));
    }

    /**
     * Recalculate payroll for a single employee (delete existing and regenerate)
     * This is useful when employee data (salary, shift, etc.) has changed
     */
    @PostMapping("/recalculate/{empId}")
    public ResponseEntity<?> recalculateEmployeePayroll(
            @RequestParam(required = false) String orgId,
            @PathVariable String empId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        
        String resolvedOrgId = resolveOrgId(orgId);
        log.info("Recalculating payroll for employee={}, org={}, year={}, month={}", 
                empId, resolvedOrgId, year, month);
        
        try {
            // Delete existing payroll for this employee (if any)
            payrollService.deleteEmployeePayroll(resolvedOrgId, empId, year, month);
            
            // Check if attendance is available
            Map<String, Object> attendanceCheck = payrollService.checkEmployeeAttendance(resolvedOrgId, empId, year, month);
            if (!(Boolean) attendanceCheck.get("available")) {
                return ResponseEntity.badRequest().body(attendanceCheck);
            }
            
            // Generate fresh payroll
            Payroll payroll = payrollService.generatePayroll(resolvedOrgId, empId, year, month);
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "Payroll recalculated successfully");
            response.put("payroll", payroll);
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Error recalculating payroll: {}", e.getMessage(), e);
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(response);
        }
    }

    // ============ RETRIEVAL ============

    /**
     * Get monthly payroll for all employees
     */
    @GetMapping
    public ResponseEntity<List<Payroll>> getMonthlyPayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.getMonthlyPayroll(resolveOrgId(orgId), year, month));
    }

    /**
     * Bank transfer list grouped by device (Mar-12 payroll UI).
     * Must be declared before /{id} so "bank-transfer-list" is not parsed as an id.
     */
    @GetMapping("/bank-transfer-list")
    public ResponseEntity<Map<String, Object>> getBankTransferList(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month,
            @RequestParam(required = false) String deviceCode) {
        return ResponseEntity.ok(
                payrollService.getBankTransferList(resolveOrgId(orgId), year, month, deviceCode));
    }

    /**
     * Employees with attendance but no payroll yet for the month (Mar-12 payroll UI).
     */
    @GetMapping("/pending-employees")
    public ResponseEntity<List<Map<String, Object>>> getPendingPayrollEmployees(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(
                payrollService.getPendingPayrollEmployees(resolveOrgId(orgId), year, month));
    }

    /**
     * Bank transfer PDF for selected payroll rows (Mar-12 payroll UI).
     */
    @PostMapping("/bank-transfer-pdf")
    public ResponseEntity<byte[]> generateBankTransferPdf(@RequestBody Map<String, Object> body) {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            return ResponseEntity.status(403).body("Tenant context not set".getBytes(StandardCharsets.UTF_8));
        }
        List<Long> payrollIds = parseLongIds(body != null ? body.get("payrollIds") : null);
        if (payrollIds.isEmpty()) {
            return ResponseEntity.badRequest().body("No payroll IDs provided".getBytes(StandardCharsets.UTF_8));
        }
        String amountType = body != null && body.get("amountType") != null
                ? String.valueOf(body.get("amountType")).toUpperCase() : "NET";
        if (!"GROSS".equals(amountType)) {
            amountType = "NET";
        }
        List<String> banksOnSeparatePages = new ArrayList<>();
        Object banksObj = body != null ? body.get("banksOnSeparatePages") : null;
        if (banksObj instanceof List<?> list) {
            for (Object o : list) {
                if (o != null) banksOnSeparatePages.add(String.valueOf(o).trim());
            }
        }
        try {
            byte[] pdfBytes = payslipService.generateBankTransferPdf(
                    payrollIds, tenantId, amountType, banksOnSeparatePages);
            return ResponseEntity.ok()
                    .header("Content-Type", "application/pdf")
                    .header("Content-Disposition", "attachment; filename=Employee_Bank_Details_Format.pdf")
                    .body(pdfBytes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(e.getMessage().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Failed to generate bank transfer PDF", e);
            return ResponseEntity.status(500)
                    .body(("Failed to generate PDF: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Single payslip PDF.
     */
    @GetMapping("/{id}/payslip")
    public ResponseEntity<byte[]> generatePayslip(@PathVariable Long id) {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            return ResponseEntity.status(403).body("Tenant context not set".getBytes(StandardCharsets.UTF_8));
        }
        try {
            byte[] pdfBytes = payslipService.generatePayslip(id, tenantId);
            return ResponseEntity.ok()
                    .header("Content-Type", "application/pdf")
                    .header("Content-Disposition", "attachment; filename=payslip.pdf")
                    .body(pdfBytes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(403).body(e.getMessage().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Failed to generate payslip for payroll ID: {}", id, e);
            return ResponseEntity.status(500)
                    .body(("Failed to generate payslip: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Combined payslip PDF for selected payroll IDs (Mar-12 payroll UI).
     */
    @PostMapping("/payslips/bulk")
    public ResponseEntity<byte[]> generateBulkPayslips(@RequestBody List<Long> payrollIds) {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            return ResponseEntity.status(403).body("Tenant context not set".getBytes(StandardCharsets.UTF_8));
        }
        if (payrollIds == null || payrollIds.isEmpty()) {
            return ResponseEntity.badRequest().body("No payroll IDs provided".getBytes(StandardCharsets.UTF_8));
        }
        try {
            byte[] pdfBytes = payslipService.generateCombinedPayslips(payrollIds, tenantId);
            return ResponseEntity.ok()
                    .header("Content-Type", "application/pdf")
                    .header("Content-Disposition", "inline; filename=combined_payslips.pdf")
                    .body(pdfBytes);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(400).body(e.getMessage().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("Failed to generate bulk payslips", e);
            return ResponseEntity.status(500)
                    .body(("Failed to generate bulk payslips: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * Get payroll by ID
     */
    @GetMapping("/{id}")
    public ResponseEntity<Payroll> getPayroll(@PathVariable Long id) {
        return payrollService.getPayroll(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * Get employee payroll history
     */
    @GetMapping("/employee/{empId}")
    public ResponseEntity<List<Payroll>> getEmployeePayrollHistory(
            @RequestParam(required = false) String orgId,
            @PathVariable String empId) {
        return ResponseEntity.ok(payrollService.getEmployeePayrollHistory(resolveOrgId(orgId), empId));
    }

    /**
     * Get payroll summary for a month
     */
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> getPayrollSummary(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.getPayrollSummary(resolveOrgId(orgId), year, month));
    }

    /**
     * Get list of employees who were skipped (no attendance for the month)
     */
    @GetMapping("/skipped")
    public ResponseEntity<Map<String, Object>> getSkippedEmployees(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.getSkippedEmployees(resolveOrgId(orgId), year, month));
    }

    /**
     * Get detailed payroll with loan, leave, and advance info for verification
     */
    @GetMapping("/{id}/details")
    public ResponseEntity<Map<String, Object>> getPayrollDetails(@PathVariable Long id) {
        return ResponseEntity.ok(payrollService.getPayrollDetails(id));
    }

    /**
     * Get all payrolls with detailed info for a month (for admin verification)
     */
    @GetMapping("/detailed")
    public ResponseEntity<List<Map<String, Object>>> getDetailedMonthlyPayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.getDetailedMonthlyPayroll(resolveOrgId(orgId), year, month));
    }

    /**
     * Get only PAID payrolls for salary sheet display
     */
    @GetMapping("/paid")
    public ResponseEntity<List<Payroll>> getPaidPayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        return ResponseEntity.ok(payrollService.getPaidPayroll(resolveOrgId(orgId), year, month));
    }

    /**
     * Export payroll payment sheet to Excel
     */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportPayrollSheet(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) throws IOException {
        String resolvedOrgId = resolveOrgId(orgId);
        List<Payroll> payrolls = payrollService.getMonthlyPayroll(resolvedOrgId, year, month);
        
        if (payrolls.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        
        byte[] excelData = payrollExcelService.exportPayrollSheet(resolvedOrgId, year, month, payrolls);
        
        String filename = "Payroll_" + 
                java.time.Month.of(month).name() + "_" + year + ".xlsx";
        
        return ResponseEntity.ok()
                .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .body(excelData);
    }

    // ============ UPDATE ============

    /**
     * Update payroll (for manual adjustments like advance, due, bonus)
     */
    @PutMapping("/{id}")
    public ResponseEntity<Payroll> updatePayroll(
            @PathVariable Long id,
            @RequestBody Payroll updates) {
        try {
            return ResponseEntity.ok(payrollService.updatePayroll(id, updates));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * Update advance amount for an employee (Admin can give advance)
     * This advance will be tracked and deducted from salary
     */
    @PutMapping("/{id}/advance")
    public ResponseEntity<Payroll> updateAdvance(
            @PathVariable Long id,
            @RequestBody Map<String, Object> request) {
        try {
            BigDecimal manualAdvance = new BigDecimal(request.get("manualAdvance").toString());
            String remarks = (String) request.getOrDefault("remarks", "");
            return ResponseEntity.ok(payrollService.updateManualAdvance(id, manualAdvance, remarks));
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * Update due amount for an employee (Previous outstanding dues)
     */
    @PutMapping("/{id}/due")
    public ResponseEntity<Payroll> updateDue(
            @PathVariable Long id,
            @RequestBody Map<String, Object> request) {
        try {
            BigDecimal due = new BigDecimal(request.get("due").toString());
            String remarks = (String) request.getOrDefault("remarks", "");
            return ResponseEntity.ok(payrollService.updateDue(id, due, remarks));
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * Update flexible loan deduction for an employee
     * Admin can adjust how much to deduct from flexible loans
     */
    @PutMapping("/{id}/flexible-loan")
    public ResponseEntity<?> updateFlexibleLoanDeduction(
            @PathVariable Long id,
            @RequestBody Map<String, Object> request) {
        try {
            BigDecimal amount = new BigDecimal(request.get("amount").toString());
            Long loanId = request.get("loanId") != null ? 
                    Long.parseLong(request.get("loanId").toString()) : null;
            String remarks = (String) request.getOrDefault("remarks", "");
            
            return ResponseEntity.ok(payrollService.updateFlexibleLoanDeduction(id, amount, loanId, remarks));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
    
    /**
     * Manually adjust loan amount for non-EMI loans
     * Admin can type the exact loan amount to deduct
     */
    @PutMapping("/{id}/adjust-loan")
    public ResponseEntity<?> adjustLoanAmount(
            @PathVariable Long id,
            @RequestBody Map<String, Object> request) {
        try {
            BigDecimal loanAmount = new BigDecimal(request.get("loanAmount").toString());
            String remarks = (String) request.getOrDefault("remarks", "Manual loan adjustment");
            
            Payroll payroll = payrollService.getPayroll(id)
                    .orElseThrow(() -> new IllegalArgumentException("Payroll not found: " + id));
            if (payroll.getStatus() != com.example.hrms.payroll.domain.enums.PayrollStatus.DRAFT) {
                return ResponseEntity.badRequest().body(Map.of("error", "Can only adjust loan for DRAFT payroll"));
            }
            
            // Set manual loan amount
            payroll.setLoanDeduction(loanAmount);
            payroll.setScheduledLoanAmount(loanAmount);
            payroll.setAdjustedLoanAmount(loanAmount);
            payroll.setAdvance(loanAmount);
            
            // Recalculate totals
            payroll.calculateTotals();
            
            payroll = payrollService.updatePayroll(id, payroll);
            
            return ResponseEntity.ok(Map.of(
                "message", "Loan amount adjusted successfully",
                "loanAmount", loanAmount,
                "netSalary", payroll.getNetSalary()
            ));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Get outstanding loan dues for an employee
     * Returns overdue EMIs that need to be collected
     */
    @GetMapping("/outstanding-dues/{empId}")
    public ResponseEntity<Map<String, Object>> getOutstandingDues(
            @PathVariable String empId) {
        String tenantId = com.example.hrms.tenant.TenantContext.getTenantId();
        return ResponseEntity.ok(payrollService.getOutstandingLoanDues(tenantId, empId));
    }

    /**
     * Get loan and due info for an employee (for Edit Payroll modal)
     * Returns current loan EMI, overdue dues, and active loans
     */
    @GetMapping("/loan-info/{empId}")
    public ResponseEntity<Map<String, Object>> getLoanInfoForPayroll(
            @PathVariable String empId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        String tenantId = com.example.hrms.tenant.TenantContext.getTenantId();
        return ResponseEntity.ok(payrollService.getLoanInfoForPayroll(tenantId, empId, year, month));
    }

    // ============ APPROVAL ============

    /**
     * Approve single payroll
     */
    @PostMapping("/{id}/approve")
    public ResponseEntity<Payroll> approvePayroll(
            @PathVariable Long id,
            @RequestParam(required = false) String approvedBy) {
        return ResponseEntity.ok(payrollService.approvePayroll(id, approvedBy));
    }

    /**
     * Approve all payrolls for a month
     */
    @PostMapping("/approve-all")
    public ResponseEntity<List<Payroll>> approveMonthlyPayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month,
            @RequestParam(required = false) String approvedBy) {
        return ResponseEntity.ok(payrollService.approveMonthlyPayroll(resolveOrgId(orgId), year, month, approvedBy));
    }

    // ============ PAYMENT ============

    /**
     * Mark single payroll as paid with payment details
     */
    @PostMapping("/{id}/pay")
    public ResponseEntity<Payroll> markAsPaid(
            @PathVariable Long id,
            @RequestBody PaymentRequest request) {
        try {
            PaymentMode mode = request.paymentMode != null ? 
                    PaymentMode.valueOf(request.paymentMode) : PaymentMode.BANK_TRANSFER;
            
            return ResponseEntity.ok(payrollService.markAsPaid(
                    id, 
                    mode,
                    request.transactionReference,
                    request.bankName,
                    request.bankAccount,
                    request.upiId,
                    request.chequeNumber,
                    request.paidBy
            ));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * Process bulk payment for a month
     * DISABLED: Feature will be launched later
     */
    @PostMapping("/pay-all")
    public ResponseEntity<Map<String, String>> processMonthlyPayment(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month,
            @RequestBody PaymentRequest request) {
        // Feature disabled - will be launched later
        return ResponseEntity.status(503).body(Map.of(
            "error", "Pay All feature is currently disabled. Will be launched later."
        ));
        // Original implementation (commented out for future use):
        // PaymentMode mode = request.paymentMode != null ? 
        //         PaymentMode.valueOf(request.paymentMode) : PaymentMode.BANK_TRANSFER;
        // return ResponseEntity.ok(payrollService.processMonthlyPayment(
        //         resolveOrgId(orgId), year, month, mode, request.paidBy));
    }

    // ============ DELETE ============

    /**
     * Delete single payroll (only if DRAFT)
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deletePayroll(@PathVariable Long id) {
        try {
            payrollService.deletePayroll(id);
            return ResponseEntity.ok().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    /**
     * Delete all payrolls for a month (only if all are DRAFT)
     */
    @DeleteMapping
    public ResponseEntity<Map<String, Object>> deleteMonthlyPayroll(
            @RequestParam(required = false) String orgId,
            @RequestParam Integer year,
            @RequestParam Integer month) {
        String resolvedOrgId = resolveOrgId(orgId);
        log.info("🗑️ Delete request for payroll: orgId={}, year={}, month={}", resolvedOrgId, year, month);
        try {
            int deletedCount = payrollService.deleteMonthlyPayroll(resolvedOrgId, year, month);
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("deleted", deletedCount);
            response.put("message", deletedCount + " payroll record(s) deleted");
            return ResponseEntity.ok(response);
        } catch (IllegalStateException e) {
            log.warn("⚠️ Cannot delete payrolls: {}", e.getMessage());
            Map<String, Object> response = new HashMap<>();
            response.put("success", false);
            response.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(response);
        }
    }

    // ============ HELPERS ============

    private ResponseEntity<?> validateMonthYear(Integer year, Integer month) {
        if (year == null || month == null || month < 1 || month > 12 || year < 2000 || year > 2100) {
            Map<String, Object> err = new HashMap<>();
            err.put("success", false);
            err.put("error", "Valid month (1-12) and year (2000-2100) are required. Payroll runs only for the selected month and year.");
            return ResponseEntity.badRequest().body(err);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private String buildGenerateMessage(int generatedCount, Map<String, Object> genResult) {
        List<?> skippedNoAtt = (List<?>) genResult.get("skippedNoAttendance");
        List<?> skippedMissing = (List<?>) genResult.get("skippedMissingPunch");
        int noAtt = skippedNoAtt != null ? skippedNoAtt.size() : 0;
        int missing = skippedMissing != null ? skippedMissing.size() : 0;
        StringBuilder msg = new StringBuilder();
        msg.append("Payroll generated for ").append(generatedCount).append(" employee(s).");
        if (missing > 0) {
            msg.append(" ").append(missing).append(" skipped (fix missing punch first).");
        }
        if (noAtt > 0) {
            msg.append(" ").append(noAtt).append(" skipped (no attendance).");
        }
        return msg.toString();
    }

    private List<Long> parseLongIds(Object idsObj) {
        List<Long> ids = new ArrayList<>();
        if (!(idsObj instanceof List<?> list)) {
            return ids;
        }
        for (Object o : list) {
            if (o instanceof Number n) {
                ids.add(n.longValue());
            } else if (o != null) {
                ids.add(Long.parseLong(o.toString()));
            }
        }
        return ids;
    }

    // ============ DTO ============

    public static class PaymentRequest {
        public String paymentMode;        // BANK_TRANSFER, UPI, CASH, CHEQUE, NEFT, RTGS, IMPS
        public String transactionReference;
        public String bankName;
        public String bankAccount;
        public String upiId;
        public String chequeNumber;
        public String paidBy;
    }
}
