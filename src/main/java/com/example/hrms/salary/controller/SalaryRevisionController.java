package com.example.hrms.salary.controller;

import com.example.hrms.salary.dto.SalaryRevisionDTO;
import com.example.hrms.salary.dto.SalaryRevisionRequest;
import com.example.hrms.salary.service.SalaryRevisionService;
import com.example.hrms.service.excel.EmployeeSalaryExcelService;
import com.example.hrms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Salary revision APIs — single, bulk, Excel, and history / growth.
 * Path/request param names are explicit so runtime works even without javac -parameters.
 */
@RestController
@RequestMapping("/api/salary-revisions")
@RequiredArgsConstructor
@Slf4j
public class SalaryRevisionController {

    private final SalaryRevisionService revisionService;
    private final EmployeeSalaryExcelService salaryExcelService;

    /** One-by-one salary revision. */
    @PostMapping("/single")
    public ResponseEntity<Map<String, Object>> reviseSingle(@RequestBody SalaryRevisionRequest request) {
        log.info("Single salary revision emp={} tenant={}", request.getEmpCode(), TenantContext.getTenantId());
        return ResponseEntity.ok(revisionService.reviseSingle(request));
    }

    /** Bulk revision by % or fixed add amount (selected employees or all active). */
    @PostMapping("/bulk")
    public ResponseEntity<Map<String, Object>> reviseBulk(@RequestBody SalaryRevisionRequest request) {
        log.info("Bulk salary revision tenant={} applyToAll={} codes={}",
                TenantContext.getTenantId(), request.isApplyToAll(),
                request.getEmpCodes() != null ? request.getEmpCodes().size() : 0);
        return ResponseEntity.ok(revisionService.reviseBulk(request));
    }

    /** Download Excel template with current salaries. */
    @GetMapping("/template")
    public ResponseEntity<byte[]> downloadTemplate() throws IOException {
        String tenantId = TenantContext.getTenantId();
        byte[] content = salaryExcelService.generateSalaryTemplate(tenantId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=salary_revision_template.xlsx")
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(content);
    }

    /** Import Excel — updates salaries and writes revision history. */
    @PostMapping("/import")
    public ResponseEntity<Map<String, Object>> importExcel(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "remarks", required = false) String remarks) throws IOException {
        log.info("Salary revision Excel import tenant={} file={}",
                TenantContext.getTenantId(), file.getOriginalFilename());
        return ResponseEntity.ok(salaryExcelService.importSalaryUpdates(file, remarks));
    }

    /** Revision history for one employee. */
    @GetMapping("/employee/{empCode}")
    public ResponseEntity<List<SalaryRevisionDTO>> history(@PathVariable("empCode") String empCode) {
        return ResponseEntity.ok(revisionService.historyForEmployee(empCode));
    }

    /** Growth summary + full history for one employee. */
    @GetMapping("/employee/{empCode}/growth")
    public ResponseEntity<Map<String, Object>> growth(@PathVariable("empCode") String empCode) {
        return ResponseEntity.ok(revisionService.growthSummary(empCode));
    }

    /** Recent revisions across tenant (optional empCode filter). */
    @GetMapping
    public ResponseEntity<List<SalaryRevisionDTO>> recent(
            @RequestParam(value = "empCode", required = false) String empCode,
            @RequestParam(value = "limit", defaultValue = "100") int limit) {
        return ResponseEntity.ok(revisionService.recentRevisions(empCode, limit));
    }

    /** Remove a revision row; restores previous salary when it is the latest matching revision. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(
            @PathVariable("id") Long id,
            @RequestParam(value = "restoreSalary", defaultValue = "true") boolean restoreSalary) {
        log.info("Delete salary revision id={} restore={} tenant={}", id, restoreSalary, TenantContext.getTenantId());
        try {
            return ResponseEntity.ok(revisionService.deleteRevision(id, restoreSalary));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

}
