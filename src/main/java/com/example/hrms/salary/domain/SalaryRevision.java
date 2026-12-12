package com.example.hrms.salary.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Audit trail for employee salary changes.
 * Each row captures previous/new salary components and growth %.
 */
@Entity
@Table(name = "salary_revisions",
       indexes = {
           @Index(name = "idx_sal_rev_tenant_emp", columnList = "tenant_id, emp_code"),
           @Index(name = "idx_sal_rev_tenant_date", columnList = "tenant_id, effective_from"),
           @Index(name = "idx_sal_rev_batch", columnList = "batch_id")
       })
public class SalaryRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, length = 50)
    private String tenantId;

    @Column(name = "emp_code", nullable = false, length = 50)
    private String empCode;

    @Column(name = "employee_name", length = 200)
    private String employeeName;

    @Column(name = "previous_base_salary", precision = 12, scale = 2)
    private BigDecimal previousBaseSalary = BigDecimal.ZERO;

    @Column(name = "new_base_salary", precision = 12, scale = 2)
    private BigDecimal newBaseSalary = BigDecimal.ZERO;

    @Column(name = "previous_increment", precision = 12, scale = 2)
    private BigDecimal previousIncrement = BigDecimal.ZERO;

    @Column(name = "new_increment", precision = 12, scale = 2)
    private BigDecimal newIncrement = BigDecimal.ZERO;

    @Column(name = "previous_total", precision = 12, scale = 2)
    private BigDecimal previousTotal = BigDecimal.ZERO;

    @Column(name = "new_total", precision = 12, scale = 2)
    private BigDecimal newTotal = BigDecimal.ZERO;

    /** Percentage growth of total salary vs previous total. */
    @Column(name = "growth_percent", precision = 8, scale = 2)
    private BigDecimal growthPercent = BigDecimal.ZERO;

    @Column(name = "absolute_change", precision = 12, scale = 2)
    private BigDecimal absoluteChange = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "revision_type", nullable = false, length = 30)
    private RevisionType revisionType = RevisionType.MANUAL;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(length = 500)
    private String remarks;

    @Column(name = "revised_by", length = 100)
    private String revisedBy;

    /** Groups bulk revisions from one admin action / Excel upload. */
    @Column(name = "batch_id", length = 64)
    private String batchId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public enum RevisionType {
        MANUAL,          // one-by-one
        BULK_PERCENT,    // bulk % increase
        BULK_ABSOLUTE,   // bulk fixed amount
        EXCEL_IMPORT     // Excel template upload
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getEmpCode() { return empCode; }
    public void setEmpCode(String empCode) { this.empCode = empCode; }

    public String getEmployeeName() { return employeeName; }
    public void setEmployeeName(String employeeName) { this.employeeName = employeeName; }

    public BigDecimal getPreviousBaseSalary() { return previousBaseSalary; }
    public void setPreviousBaseSalary(BigDecimal previousBaseSalary) { this.previousBaseSalary = previousBaseSalary; }

    public BigDecimal getNewBaseSalary() { return newBaseSalary; }
    public void setNewBaseSalary(BigDecimal newBaseSalary) { this.newBaseSalary = newBaseSalary; }

    public BigDecimal getPreviousIncrement() { return previousIncrement; }
    public void setPreviousIncrement(BigDecimal previousIncrement) { this.previousIncrement = previousIncrement; }

    public BigDecimal getNewIncrement() { return newIncrement; }
    public void setNewIncrement(BigDecimal newIncrement) { this.newIncrement = newIncrement; }

    public BigDecimal getPreviousTotal() { return previousTotal; }
    public void setPreviousTotal(BigDecimal previousTotal) { this.previousTotal = previousTotal; }

    public BigDecimal getNewTotal() { return newTotal; }
    public void setNewTotal(BigDecimal newTotal) { this.newTotal = newTotal; }

    public BigDecimal getGrowthPercent() { return growthPercent; }
    public void setGrowthPercent(BigDecimal growthPercent) { this.growthPercent = growthPercent; }

    public BigDecimal getAbsoluteChange() { return absoluteChange; }
    public void setAbsoluteChange(BigDecimal absoluteChange) { this.absoluteChange = absoluteChange; }

    public RevisionType getRevisionType() { return revisionType; }
    public void setRevisionType(RevisionType revisionType) { this.revisionType = revisionType; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }

    public String getRevisedBy() { return revisedBy; }
    public void setRevisedBy(String revisedBy) { this.revisedBy = revisedBy; }

    public String getBatchId() { return batchId; }
    public void setBatchId(String batchId) { this.batchId = batchId; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
