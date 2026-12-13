package com.example.hrms.salary.service;

import com.example.hrms.auth.domain.User;
import com.example.hrms.auth.service.AuthService;
import com.example.hrms.domain.Employee;
import com.example.hrms.domain.enums.EmployeeStatus;
import com.example.hrms.repo.EmployeeRepository;
import com.example.hrms.salary.domain.SalaryRevision;
import com.example.hrms.salary.domain.SalaryRevision.RevisionType;
import com.example.hrms.salary.dto.SalaryRevisionDTO;
import com.example.hrms.salary.dto.SalaryRevisionRequest;
import com.example.hrms.salary.repo.SalaryRevisionRepository;
import com.example.hrms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class SalaryRevisionService {

    private final SalaryRevisionRepository revisionRepo;
    private final EmployeeRepository employeeRepo;
    private final AuthService authService;

    @Transactional
    public Map<String, Object> reviseSingle(SalaryRevisionRequest request) {
        if (request.getEmpCode() == null || request.getEmpCode().isBlank()) {
            return fail("empCode is required");
        }
        String batchId = UUID.randomUUID().toString().substring(0, 8);
        List<String> errors = new ArrayList<>();
        Optional<SalaryRevisionDTO> dto = applyToEmployee(
                request.getEmpCode().trim(), request, batchId, resolveType(request), errors);

        Map<String, Object> result = new HashMap<>();
        result.put("success", dto.isPresent());
        result.put("updatedCount", dto.isPresent() ? 1 : 0);
        result.put("errors", errors);
        result.put("batchId", batchId);
        dto.ifPresent(d -> result.put("revision", d));
        result.put("message", dto.isPresent()
                ? "Salary revised for " + request.getEmpCode()
                : (errors.isEmpty() ? "No change applied" : errors.get(0)));
        return result;
    }

    @Transactional
    public Map<String, Object> reviseBulk(SalaryRevisionRequest request) {
        String tenantId = requireTenant();
        List<String> targets = resolveTargets(tenantId, request);
        if (targets.isEmpty()) {
            return fail("No employees selected for revision");
        }

        String mode = request.getMode() != null ? request.getMode().toUpperCase() : "ABSOLUTE";
        if ("PERCENT".equals(mode) && (request.getPercentIncrease() == null)) {
            return fail("percentIncrease is required for PERCENT mode");
        }
        if ("ABSOLUTE".equals(mode)
                && request.getAddAmount() == null
                && request.getNewBaseSalary() == null
                && request.getEmpCodes() != null && request.getEmpCodes().size() > 1) {
            // bulk absolute without addAmount only makes sense for single; require addAmount
            return fail("addAmount (or percentIncrease) is required for bulk absolute revision");
        }

        String batchId = UUID.randomUUID().toString().substring(0, 8);
        List<String> errors = new ArrayList<>();
        List<SalaryRevisionDTO> revisions = new ArrayList<>();
        RevisionType type = resolveType(request);

        for (String code : targets) {
            applyToEmployee(code, request, batchId, type, errors).ifPresent(revisions::add);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", errors.isEmpty());
        result.put("updatedCount", revisions.size());
        result.put("skippedCount", targets.size() - revisions.size());
        result.put("errors", errors);
        result.put("batchId", batchId);
        result.put("revisions", revisions);
        result.put("message", String.format("Revised %d of %d employees", revisions.size(), targets.size()));
        return result;
    }

    /**
     * Record a revision after Excel import (or any external absolute set of values).
     */
    @Transactional
    public SalaryRevision recordAbsoluteChange(
            Employee emp,
            BigDecimal previousBase,
            BigDecimal previousIncr,
            BigDecimal newBase,
            BigDecimal newIncr,
            LocalDate effectiveFrom,
            String remarks,
            String revisedBy,
            String batchId,
            RevisionType type) {

        SalaryRevision rev = buildRevision(
                emp, previousBase, previousIncr, newBase, newIncr,
                effectiveFrom, remarks, revisedBy, batchId, type);
        return revisionRepo.save(rev);
    }

    @Transactional(readOnly = true)
    public List<SalaryRevisionDTO> historyForEmployee(String empCode) {
        String tenantId = requireTenant();
        return revisionRepo
                .findByTenantIdAndEmpCodeOrderByEffectiveFromDescCreatedAtDesc(tenantId, empCode)
                .stream()
                .map(SalaryRevisionDTO::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> growthSummary(String empCode) {
        String tenantId = requireTenant();
        List<SalaryRevision> history = revisionRepo
                .findByTenantIdAndEmpCodeOrderByEffectiveFromDescCreatedAtDesc(tenantId, empCode);

        Employee emp = employeeRepo.findByTenantIdAndEmpCode(tenantId, empCode)
                .orElseThrow(() -> new IllegalArgumentException("Employee not found: " + empCode));

        BigDecimal currentBase = nz(emp.getBaseSalary());
        BigDecimal currentIncr = nz(emp.getIncrement());
        BigDecimal currentTotal = currentBase.add(currentIncr);

        BigDecimal firstTotal = currentTotal;
        if (!history.isEmpty()) {
            SalaryRevision oldest = history.get(history.size() - 1);
            firstTotal = nz(oldest.getPreviousTotal());
            if (firstTotal.compareTo(BigDecimal.ZERO) == 0) {
                firstTotal = nz(oldest.getNewTotal());
            }
        }

        BigDecimal overallGrowth = BigDecimal.ZERO;
        if (firstTotal.compareTo(BigDecimal.ZERO) > 0) {
            overallGrowth = currentTotal.subtract(firstTotal)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(firstTotal, 2, RoundingMode.HALF_UP);
        }

        BigDecimal lastGrowth = history.isEmpty() ? BigDecimal.ZERO : nz(history.get(0).getGrowthPercent());

        Map<String, Object> summary = new HashMap<>();
        summary.put("empCode", empCode);
        summary.put("employeeName", fullName(emp));
        summary.put("currentBaseSalary", currentBase);
        summary.put("currentIncrement", currentIncr);
        summary.put("currentTotal", currentTotal);
        summary.put("startingTotal", firstTotal);
        summary.put("overallGrowthPercent", overallGrowth);
        summary.put("lastRevisionGrowthPercent", lastGrowth);
        summary.put("revisionCount", history.size());
        summary.put("history", history.stream().map(SalaryRevisionDTO::from).collect(Collectors.toList()));
        return summary;
    }

    @Transactional(readOnly = true)
    public List<SalaryRevisionDTO> recentRevisions(String empCode, int limit) {
        String tenantId = requireTenant();
        List<SalaryRevision> list = revisionRepo.findRecent(tenantId, blankToNull(empCode));
        return list.stream()
                .limit(Math.max(1, Math.min(limit, 500)))
                .map(SalaryRevisionDTO::from)
                .collect(Collectors.toList());
    }


    /**
     * Remove a revision history row. If it is the latest for that employee and
     * current salary still matches the revision's "new" values, restore previous salary.
     */
    @Transactional
    public Map<String, Object> deleteRevision(Long id, boolean restoreSalary) {
        String tenantId = requireTenant();
        SalaryRevision rev = revisionRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Revision not found"));
        if (!tenantId.equals(rev.getTenantId())) {
            throw new IllegalArgumentException("Revision not found");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("id", rev.getId());
        result.put("empCode", rev.getEmpCode());
        boolean restored = false;

        Optional<SalaryRevision> latest = revisionRepo
                .findFirstByTenantIdAndEmpCodeOrderByEffectiveFromDescCreatedAtDesc(tenantId, rev.getEmpCode());
        boolean isLatest = latest.isPresent() && Objects.equals(latest.get().getId(), rev.getId());

        if (restoreSalary && isLatest) {
            Optional<Employee> empOpt = employeeRepo.findByTenantIdAndEmpCode(tenantId, rev.getEmpCode());
            if (empOpt.isPresent()) {
                Employee emp = empOpt.get();
                BigDecimal curBase = nz(emp.getBaseSalary());
                BigDecimal curIncr = nz(emp.getIncrement());
                BigDecimal revNewBase = nz(rev.getNewBaseSalary());
                BigDecimal revNewIncr = nz(rev.getNewIncrement());
                // Only restore when current salary still reflects this revision
                if (curBase.compareTo(revNewBase) == 0 && curIncr.compareTo(revNewIncr) == 0) {
                    emp.setBaseSalary(nz(rev.getPreviousBaseSalary()));
                    emp.setIncrement(nz(rev.getPreviousIncrement()));
                    employeeRepo.save(emp);
                    restored = true;
                }
            }
        }

        revisionRepo.delete(rev);
        result.put("success", true);
        result.put("restoredSalary", restored);
        result.put("wasLatest", isLatest);
        result.put("message", restored
                ? "Revision removed and salary reset to previous values for " + rev.getEmpCode()
                : (isLatest
                    ? "Revision removed for " + rev.getEmpCode() + " (salary left unchanged — current values differ)"
                    : "Older revision removed for " + rev.getEmpCode() + " (salary unchanged)"));
        log.info("Deleted salary revision id={} emp={} restored={}", id, rev.getEmpCode(), restored);
        return result;
    }

    // ----------------- internals -----------------

    private Optional<SalaryRevisionDTO> applyToEmployee(
            String empCode,
            SalaryRevisionRequest request,
            String batchId,
            RevisionType type,
            List<String> errors) {

        String tenantId = requireTenant();
        Optional<Employee> empOpt = employeeRepo.findByTenantIdAndEmpCode(tenantId, empCode);
        if (empOpt.isEmpty()) {
            errors.add("Employee not found: " + empCode);
            return Optional.empty();
        }

        Employee emp = empOpt.get();
        BigDecimal prevBase = nz(emp.getBaseSalary());
        BigDecimal prevIncr = nz(emp.getIncrement());
        BigDecimal prevTotal = prevBase.add(prevIncr);

        BigDecimal newBase;
        BigDecimal newIncr;

        String mode = request.getMode() != null ? request.getMode().toUpperCase() : "ABSOLUTE";

        if ("PERCENT".equals(mode)) {
            BigDecimal pct = request.getPercentIncrease();
            if (pct == null) {
                errors.add(empCode + ": percentIncrease required");
                return Optional.empty();
            }
            BigDecimal factor = BigDecimal.ONE.add(pct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
            if (request.isReviseTotal()) {
                newBase = prevTotal.multiply(factor).setScale(2, RoundingMode.HALF_UP);
                newIncr = BigDecimal.ZERO;
            } else {
                newBase = prevBase.multiply(factor).setScale(2, RoundingMode.HALF_UP);
                newIncr = request.getNewIncrement() != null ? nz(request.getNewIncrement()) : prevIncr;
            }
        } else {
            // ABSOLUTE
            if (request.getAddAmount() != null) {
                if (request.isReviseTotal()) {
                    newBase = prevTotal.add(request.getAddAmount()).setScale(2, RoundingMode.HALF_UP);
                    newIncr = BigDecimal.ZERO;
                } else {
                    newBase = prevBase.add(request.getAddAmount()).setScale(2, RoundingMode.HALF_UP);
                    newIncr = request.getNewIncrement() != null ? nz(request.getNewIncrement()) : prevIncr;
                }
            } else if (request.getNewBaseSalary() != null) {
                newBase = nz(request.getNewBaseSalary());
                newIncr = request.getNewIncrement() != null ? nz(request.getNewIncrement()) : prevIncr;
            } else {
                errors.add(empCode + ": provide newBaseSalary, addAmount, or percentIncrease");
                return Optional.empty();
            }
        }

        if (newBase.compareTo(BigDecimal.ZERO) < 0 || newIncr.compareTo(BigDecimal.ZERO) < 0) {
            errors.add(empCode + ": salary values cannot be negative");
            return Optional.empty();
        }

        if (newBase.compareTo(prevBase) == 0 && newIncr.compareTo(prevIncr) == 0) {
            return Optional.empty(); // no change
        }

        LocalDate effective = request.getEffectiveFrom() != null
                ? request.getEffectiveFrom() : LocalDate.now();

        emp.setBaseSalary(newBase);
        emp.setIncrement(newIncr);
        employeeRepo.save(emp);

        SalaryRevision rev = buildRevision(
                emp, prevBase, prevIncr, newBase, newIncr,
                effective, request.getRemarks(), currentUserLabel(), batchId, type);
        revisionRepo.save(rev);

        log.info("Salary revised emp={} tenant={} {} -> {} ({}%)",
                empCode, tenantId, prevTotal, rev.getNewTotal(), rev.getGrowthPercent());

        return Optional.of(SalaryRevisionDTO.from(rev));
    }

    private SalaryRevision buildRevision(
            Employee emp,
            BigDecimal prevBase,
            BigDecimal prevIncr,
            BigDecimal newBase,
            BigDecimal newIncr,
            LocalDate effectiveFrom,
            String remarks,
            String revisedBy,
            String batchId,
            RevisionType type) {

        BigDecimal prevTotal = nz(prevBase).add(nz(prevIncr));
        BigDecimal newTotal = nz(newBase).add(nz(newIncr));
        BigDecimal change = newTotal.subtract(prevTotal);
        BigDecimal growth = BigDecimal.ZERO;
        if (prevTotal.compareTo(BigDecimal.ZERO) > 0) {
            growth = change.multiply(BigDecimal.valueOf(100))
                    .divide(prevTotal, 2, RoundingMode.HALF_UP);
        } else if (newTotal.compareTo(BigDecimal.ZERO) > 0) {
            growth = BigDecimal.valueOf(100);
        }

        SalaryRevision rev = new SalaryRevision();
        rev.setTenantId(emp.getTenantId());
        rev.setEmpCode(emp.getEmpCode());
        rev.setEmployeeName(fullName(emp));
        rev.setPreviousBaseSalary(nz(prevBase));
        rev.setNewBaseSalary(nz(newBase));
        rev.setPreviousIncrement(nz(prevIncr));
        rev.setNewIncrement(nz(newIncr));
        rev.setPreviousTotal(prevTotal);
        rev.setNewTotal(newTotal);
        rev.setAbsoluteChange(change);
        rev.setGrowthPercent(growth);
        rev.setRevisionType(type != null ? type : RevisionType.MANUAL);
        rev.setEffectiveFrom(effectiveFrom != null ? effectiveFrom : LocalDate.now());
        rev.setRemarks(remarks);
        rev.setRevisedBy(revisedBy);
        rev.setBatchId(batchId);
        return rev;
    }

    private List<String> resolveTargets(String tenantId, SalaryRevisionRequest request) {
        if (request.isApplyToAll()) {
            return employeeRepo.findByTenantIdAndStatusOrderByEmpCodeAsc(tenantId, EmployeeStatus.ACTIVE)
                    .stream().map(Employee::getEmpCode).collect(Collectors.toList());
        }
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        if (request.getEmpCode() != null && !request.getEmpCode().isBlank()) {
            codes.add(request.getEmpCode().trim());
        }
        if (request.getEmpCodes() != null) {
            request.getEmpCodes().stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .forEach(codes::add);
        }
        return new ArrayList<>(codes);
    }

    private RevisionType resolveType(SalaryRevisionRequest request) {
        String mode = request.getMode() != null ? request.getMode().toUpperCase() : "ABSOLUTE";
        boolean bulk = request.isApplyToAll()
                || (request.getEmpCodes() != null && request.getEmpCodes().size() > 1);
        if ("PERCENT".equals(mode)) {
            return bulk ? RevisionType.BULK_PERCENT : RevisionType.MANUAL;
        }
        if (bulk || request.getAddAmount() != null) {
            return bulk ? RevisionType.BULK_ABSOLUTE : RevisionType.MANUAL;
        }
        return RevisionType.MANUAL;
    }

    private String currentUserLabel() {
        try {
            User u = authService.getCurrentUser();
            if (u.getEmail() != null) return u.getEmail();
            if (u.getFullName() != null) return u.getFullName();
            return String.valueOf(u.getId());
        } catch (Exception e) {
            return "system";
        }
    }

    private String requireTenant() {
        String tenantId = TenantContext.getTenantId();
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalStateException("Tenant context not set");
        }
        return tenantId;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        result.put("updatedCount", 0);
        result.put("errors", List.of(message));
        result.put("message", message);
        return result;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private static String fullName(Employee emp) {
        String first = emp.getFirstName() != null ? emp.getFirstName() : "";
        String last = emp.getLastName() != null ? emp.getLastName() : "";
        return (first + " " + last).trim();
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
