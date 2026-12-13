package com.example.hrms.workflow.controller;

import com.example.hrms.attendance.domain.ImportBatch;
import com.example.hrms.attendance.repo.BiometricDeviceRepository;
import com.example.hrms.attendance.repo.ImportBatchRepository;
import com.example.hrms.domain.enums.EmployeeStatus;
import com.example.hrms.leave.repo.LeaveCalendarRepo;
import com.example.hrms.leave.repo.LeaveTypeRepository;
import com.example.hrms.loan.domain.enums.LoanStatus;
import com.example.hrms.loan.repo.LoanRepository;
import com.example.hrms.payroll.domain.Payroll;
import com.example.hrms.payroll.domain.enums.PayrollStatus;
import com.example.hrms.payroll.repo.PayrollRepository;
import com.example.hrms.repo.EmployeeRepository;
import com.example.hrms.repo.EmployeeShiftAssignmentRepository;
import com.example.hrms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.*;

/**
 * Monthly setup workflow checklist used by the Mar-12 dashboard.
 */
@RestController
@RequestMapping("/api/workflow")
@RequiredArgsConstructor
@Slf4j
public class WorkflowStatusController {

    private final BiometricDeviceRepository biometricDeviceRepo;
    private final EmployeeRepository employeeRepo;
    private final EmployeeShiftAssignmentRepository shiftAssignmentRepo;
    private final LeaveTypeRepository leaveTypeRepo;
    private final LeaveCalendarRepo leaveCalendarRepo;
    private final LoanRepository loanRepo;
    private final ImportBatchRepository importBatchRepo;
    private final PayrollRepository payrollRepo;

    @GetMapping("/status")
    public Map<String, Object> getWorkflowStatus(
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year) {

        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            return Map.of("error", "Tenant ID is required", "completed", false);
        }

        YearMonth current = YearMonth.now();
        int selectedMonth = month != null ? month : current.getMonthValue();
        int selectedYear = year != null ? year : current.getYear();
        Long orgId = getOrgIdFromTenant(tenantId);

        Map<String, Object> response = new HashMap<>();
        response.put("month", selectedMonth);
        response.put("year", selectedYear);
        String rawMonth = YearMonth.of(selectedYear, selectedMonth).getMonth().name();
        response.put("monthName", rawMonth.charAt(0) + rawMonth.substring(1).toLowerCase());

        // Step 1 — biometric devices
        long deviceCount = biometricDeviceRepo.countByTenantId(tenantId);
        boolean hasDevices = deviceCount > 0;
        response.put("step1", createStep(
                1, "📱", "Biometric Device Creation",
                "Create and configure biometric devices for attendance tracking",
                "/devices", hasDevices, hasDevices ? "completed" : "pending", "high"));

        // Step 2 — employees
        long employeeCount = employeeRepo.countByTenantIdAndStatus(tenantId, EmployeeStatus.ACTIVE);
        if (employeeCount == 0) {
            employeeCount = employeeRepo.countByTenantId(tenantId);
        }
        boolean hasEmployees = employeeCount > 0;
        response.put("step2", createStep(
                2, "👥", "Employee Import",
                "Import employee master data",
                "/employees", hasEmployees, hasEmployees ? "completed" : "pending", "high"));

        // Step 3 — shift association
        long employeesWithShift = shiftAssignmentRepo.countEmployeesWithShift(tenantId);
        long totalEmployees = Math.max(employeeCount, 0);
        long unassignedCount = Math.max(0, totalEmployees - employeesWithShift);
        boolean allEmployeesHaveShift = totalEmployees > 0 && unassignedCount == 0;
        boolean hasShiftAssignments = employeesWithShift > 0;
        Map<String, Object> step3 = createStep(
                3, "🕐", "Shift Association",
                "Assign shifts to employees",
                "/shifts", allEmployeesHaveShift,
                allEmployeesHaveShift ? "completed" : (hasShiftAssignments ? "pending" : "pending"),
                "high");
        step3.put("totalEmployees", totalEmployees);
        step3.put("employeesWithShift", employeesWithShift);
        step3.put("unassignedCount", unassignedCount);
        if (unassignedCount > 0) {
            step3.put("warning", true);
            step3.put("warningMessage", String.format("%d employees are not assigned to any shift", unassignedCount));
        }
        response.put("step3", step3);

        // Step 4 — leave setup
        var leaveTypes = leaveTypeRepo.findByTenantIdAndActiveTrue(tenantId);
        boolean hasLeaveTypes = leaveTypes != null && !leaveTypes.isEmpty();
        var calendarLeaves = leaveCalendarRepo.findByOrgIdOrderByDateAsc(tenantId);
        long calendarLeavesCount = calendarLeaves == null ? 0 :
                calendarLeaves.stream().filter(l -> {
                    try {
                        return l.getDate() != null && l.getDate().getYear() == selectedYear;
                    } catch (Exception e) {
                        return true;
                    }
                }).count();
        boolean hasCalendarLeaves = calendarLeavesCount > 0;
        boolean leaveSetupComplete = hasLeaveTypes; // calendar optional
        Map<String, Object> step4 = createStep(
                4, "🏖️", "Leave Setup",
                "Configure leave types and calendar leaves",
                "/leaves", leaveSetupComplete,
                leaveSetupComplete ? "completed" : "pending", "medium");
        step4.put("hasLeaveTypes", hasLeaveTypes);
        step4.put("leaveTypesCount", leaveTypes == null ? 0 : leaveTypes.size());
        step4.put("hasCalendarLeaves", hasCalendarLeaves);
        step4.put("calendarLeavesCount", calendarLeavesCount);
        response.put("step4", step4);

        // Step 5 — loans (optional)
        var activeLoans = loanRepo.findByTenantIdAndStatusOrderBySanctionDateDesc(tenantId, LoanStatus.ACTIVE);
        boolean hasLoans = activeLoans != null && !activeLoans.isEmpty();
        Map<String, Object> step5 = createStep(
                5, "💰", "Loans (Optional)",
                hasLoans ? String.format("%d active loans configured", activeLoans.size())
                        : "Optional — configure employee loans if needed",
                "/loans", true, "completed", "low");
        step5.put("optional", true);
        step5.put("hasLoans", hasLoans);
        response.put("step5", step5);

        // Step 6 — attendance upload
        List<ImportBatch> batches = importBatchRepo.findByOrgIdAndMonthAndYear(orgId, selectedMonth, selectedYear);
        boolean hasAttendanceUpload = batches != null && !batches.isEmpty();
        Map<String, Object> step6 = createStep(
                6, "📤", "Attendance Upload",
                String.format("Upload attendance data for %s %d",
                        YearMonth.of(selectedYear, selectedMonth).getMonth().name(), selectedYear),
                "/attendance", hasAttendanceUpload,
                hasAttendanceUpload ? "completed" : "pending", "high");
        step6.put("batchCount", batches == null ? 0 : batches.size());
        if (hasAttendanceUpload) {
            batches.stream()
                    .map(ImportBatch::getUploadedAt)
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder())
                    .ifPresent(ts -> step6.put("lastUploadedAt", ts.toString()));
        }
        response.put("step6", step6);

        // Step 7 — payroll
        List<Payroll> payrolls = payrollRepo.findByTenantIdAndYearAndMonth(tenantId, selectedYear, selectedMonth);
        boolean hasPayroll = payrolls != null && !payrolls.isEmpty();
        long paidCount = hasPayroll ? payrolls.stream().filter(p -> p.getStatus() == PayrollStatus.PAID).count() : 0;
        long draftCount = hasPayroll ? payrolls.stream().filter(p -> p.getStatus() == PayrollStatus.DRAFT).count() : 0;
        Map<String, Object> step7 = createStep(
                7, "💵", "Payroll Generation",
                String.format("Generate payroll for %s %d",
                        YearMonth.of(selectedYear, selectedMonth).getMonth().name(), selectedYear),
                "/payroll", hasPayroll, hasPayroll ? "completed" : "pending", "high");
        step7.put("payrollCount", hasPayroll ? payrolls.size() : 0);
        step7.put("paidCount", paidCount);
        step7.put("draftCount", draftCount);
        response.put("step7", step7);

        int completedSteps = 0;
        for (int i = 1; i <= 7; i++) {
            Object step = response.get("step" + i);
            if (step instanceof Map<?, ?> m && "completed".equals(m.get("status"))) {
                completedSteps++;
            }
        }
        int totalSteps = 7;
        response.put("completedSteps", completedSteps);
        response.put("totalSteps", totalSteps);
        response.put("progressPercentage", (int) Math.round((completedSteps * 100.0) / totalSteps));
        response.put("workflowComplete", completedSteps >= totalSteps);
        response.put("readyForPayroll", hasDevices && hasEmployees && allEmployeesHaveShift && hasAttendanceUpload);

        Map<String, Object> recommended = determineRecommendedStep(response);
        response.put("recommended", recommended);
        response.put("message", recommended.getOrDefault("message",
                completedSteps >= totalSteps
                        ? "All workflow steps completed for this month!"
                        : "Continue your monthly setup"));

        return response;
    }

    private Map<String, Object> determineRecommendedStep(Map<String, Object> response) {
        String[] order = {"step1", "step2", "step3", "step4", "step6", "step7"}; // skip optional loans
        String[] messages = {
                "Start by creating biometric devices for attendance tracking",
                "Next, import employee master data",
                "Assign shifts to all employees",
                "Configure leave types and calendar leaves",
                "Upload attendance for this month",
                "Generate payroll for this month"
        };
        for (int i = 0; i < order.length; i++) {
            Object step = response.get(order[i]);
            if (step instanceof Map<?, ?> m && !"completed".equals(m.get("status"))) {
                Map<String, Object> rec = new LinkedHashMap<>();
                rec.put("step", m.get("step"));
                rec.put("url", m.get("url"));
                rec.put("description", m.get("description"));
                rec.put("priority", m.get("priority"));
                rec.put("message", messages[i]);
                return rec;
            }
        }
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("message", "All workflow steps completed for this month!");
        return done;
    }

    private Map<String, Object> createStep(
            int stepNumber, String icon, String title, String description,
            String url, boolean completed, String status, String priority) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("step", stepNumber);
        step.put("icon", icon);
        step.put("name", title);   // Mar-12 UI reads step.name.split(...)
        step.put("title", title);
        step.put("description", description);
        step.put("url", url);
        step.put("completed", completed);
        step.put("status", status);
        step.put("priority", priority);
        return step;
    }

    private Long getOrgIdFromTenant(String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            return 1L;
        }
        return (long) Math.abs(tenantId.hashCode()) + 10000L;
    }
}
