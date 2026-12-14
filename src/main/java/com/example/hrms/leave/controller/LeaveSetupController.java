package com.example.hrms.leave.controller;

import com.example.hrms.leave.domain.LeaveCalendar;
import com.example.hrms.leave.domain.LeaveType;
import com.example.hrms.leave.repo.LeaveCalendarRepo;
import com.example.hrms.leave.repo.LeaveTypeRepository;
import com.example.hrms.tenant.TenantContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Leave setup checklist used by the Mar-12 Leaves UI (/api/leave/setup/status).
 */
@RestController
@RequestMapping("/api/leave/setup")
public class LeaveSetupController {

    private final LeaveTypeRepository leaveTypeRepository;
    private final LeaveCalendarRepo leaveCalendarRepo;

    public LeaveSetupController(LeaveTypeRepository leaveTypeRepository,
                                LeaveCalendarRepo leaveCalendarRepo) {
        this.leaveTypeRepository = leaveTypeRepository;
        this.leaveCalendarRepo = leaveCalendarRepo;
    }

    @GetMapping("/status")
    public Map<String, Object> getSetupStatus(@RequestParam(required = false) String orgId) {
        String tenantId = (orgId != null && !orgId.isEmpty()) ? orgId : TenantContext.getTenantId();
        if (tenantId == null || tenantId.isEmpty()) {
            return Map.of("error", "Tenant ID is required", "completed", false);
        }

        List<LeaveType> leaveTypes = leaveTypeRepository.findByTenantIdAndActiveTrue(tenantId);
        boolean hasLeaveTypes = !leaveTypes.isEmpty();
        int leaveTypesCount = leaveTypes.size();

        int year = LocalDate.now().getYear();
        List<LeaveCalendar> calendar = leaveCalendarRepo.findByOrgIdOrderByDateAsc(tenantId);
        long calendarThisYear = calendar.stream()
                .filter(c -> c.getDate() != null && c.getDate().getYear() == year)
                .count();
        boolean hasCalendarLeaves = calendarThisYear > 0;
        boolean setupComplete = hasLeaveTypes && hasCalendarLeaves;

        int completedSteps = (hasLeaveTypes ? 1 : 0) + (hasCalendarLeaves ? 1 : 0);
        int totalSteps = 2;
        int progressPercentage = (completedSteps * 100) / totalSteps;

        String nextStep;
        String nextMessage;
        String nextUrl;
        if (!hasLeaveTypes) {
            nextStep = "CREATE_LEAVE_TYPES";
            nextMessage = "Start by creating leave types (e.g., Sick Leave, Casual Leave)";
            nextUrl = "/leaves?tab=leave-types";
        } else if (!hasCalendarLeaves) {
            nextStep = "CREATE_CALENDAR_LEAVES";
            nextMessage = "Next, add public holidays and calendar leaves";
            nextUrl = "/leaves?tab=calendar";
        } else {
            nextStep = "MARK_EMPLOYEE_LEAVES";
            nextMessage = "Setup complete! You can now mark employee leaves";
            nextUrl = "/leaves?tab=mark-leave";
        }

        Map<String, Object> step1 = new HashMap<>();
        step1.put("step", 1);
        step1.put("name", "Create Leave Types");
        step1.put("description", "Define company leave types (Sick Leave, Casual Leave, etc.)");
        step1.put("completed", hasLeaveTypes);
        step1.put("count", leaveTypesCount);
        step1.put("url", "/leaves?tab=leave-types");
        step1.put("icon", "📋");

        Map<String, Object> step2 = new HashMap<>();
        step2.put("step", 2);
        step2.put("name", "Create Calendar Leaves");
        step2.put("description", "Add public holidays and company-wide calendar leaves");
        step2.put("completed", hasCalendarLeaves);
        step2.put("count", (int) calendarThisYear);
        step2.put("url", "/leaves?tab=calendar");
        step2.put("icon", "📅");

        Map<String, Object> step3 = new HashMap<>();
        step3.put("step", 3);
        step3.put("name", "Mark Employee Leaves");
        step3.put("description", "Add leaves for employees (past or future dates)");
        step3.put("completed", setupComplete);
        step3.put("url", "/leaves?tab=mark-leave");
        step3.put("icon", "✅");

        Map<String, Object> response = new HashMap<>();
        response.put("setupComplete", setupComplete);
        response.put("progressPercentage", progressPercentage);
        response.put("completedSteps", completedSteps);
        response.put("totalSteps", totalSteps);
        response.put("hasLeaveTypes", hasLeaveTypes);
        response.put("hasCalendarLeaves", hasCalendarLeaves);
        response.put("canMarkLeaves", hasLeaveTypes);
        response.put("leaveTypesCount", leaveTypesCount);
        response.put("calendarLeavesCount", (int) calendarThisYear);
        response.put("readyToMarkLeaves", hasLeaveTypes);
        response.put("nextStep", nextStep);
        response.put("nextMessage", nextMessage);
        response.put("nextUrl", nextUrl);
        response.put("step1", step1);
        response.put("step2", step2);
        response.put("step3", step3);
        return response;
    }
}
