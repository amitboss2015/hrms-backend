package com.example.hrms.salary.dto;

import com.example.hrms.salary.domain.SalaryRevision;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class SalaryRevisionDTO {
    private Long id;
    private String empCode;
    private String employeeName;
    private BigDecimal previousBaseSalary;
    private BigDecimal newBaseSalary;
    private BigDecimal previousIncrement;
    private BigDecimal newIncrement;
    private BigDecimal previousTotal;
    private BigDecimal newTotal;
    private BigDecimal growthPercent;
    private BigDecimal absoluteChange;
    private String revisionType;
    private LocalDate effectiveFrom;
    private String remarks;
    private String revisedBy;
    private String batchId;
    private Instant createdAt;

    public static SalaryRevisionDTO from(SalaryRevision r) {
        SalaryRevisionDTO d = new SalaryRevisionDTO();
        d.id = r.getId();
        d.empCode = r.getEmpCode();
        d.employeeName = r.getEmployeeName();
        d.previousBaseSalary = r.getPreviousBaseSalary();
        d.newBaseSalary = r.getNewBaseSalary();
        d.previousIncrement = r.getPreviousIncrement();
        d.newIncrement = r.getNewIncrement();
        d.previousTotal = r.getPreviousTotal();
        d.newTotal = r.getNewTotal();
        d.growthPercent = r.getGrowthPercent();
        d.absoluteChange = r.getAbsoluteChange();
        d.revisionType = r.getRevisionType() != null ? r.getRevisionType().name() : null;
        d.effectiveFrom = r.getEffectiveFrom();
        d.remarks = r.getRemarks();
        d.revisedBy = r.getRevisedBy();
        d.batchId = r.getBatchId();
        d.createdAt = r.getCreatedAt();
        return d;
    }

    public Long getId() { return id; }
    public String getEmpCode() { return empCode; }
    public String getEmployeeName() { return employeeName; }
    public BigDecimal getPreviousBaseSalary() { return previousBaseSalary; }
    public BigDecimal getNewBaseSalary() { return newBaseSalary; }
    public BigDecimal getPreviousIncrement() { return previousIncrement; }
    public BigDecimal getNewIncrement() { return newIncrement; }
    public BigDecimal getPreviousTotal() { return previousTotal; }
    public BigDecimal getNewTotal() { return newTotal; }
    public BigDecimal getGrowthPercent() { return growthPercent; }
    public BigDecimal getAbsoluteChange() { return absoluteChange; }
    public String getRevisionType() { return revisionType; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public String getRemarks() { return remarks; }
    public String getRevisedBy() { return revisedBy; }
    public String getBatchId() { return batchId; }
    public Instant getCreatedAt() { return createdAt; }
}
