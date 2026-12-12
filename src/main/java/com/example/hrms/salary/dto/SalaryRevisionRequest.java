package com.example.hrms.salary.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Request for single or bulk salary revision.
 */
public class SalaryRevisionRequest {

    /** Required for single revision; optional when using empCodes list. */
    private String empCode;

    /** For bulk: list of emp codes (empty / null = all active when applyToAll=true). */
    private List<String> empCodes;

    private boolean applyToAll = false;

    /** ABSOLUTE | PERCENT — how to compute new base salary from current total/base. */
    private String mode = "ABSOLUTE";

    /**
     * For ABSOLUTE: new base salary (preferred) OR amount to add if addAmount is set.
     * For PERCENT: percentage increase applied to current base salary.
     */
    private BigDecimal newBaseSalary;
    private BigDecimal newIncrement;
    private BigDecimal percentIncrease;
    private BigDecimal addAmount;

    /** If true, apply percent/addAmount to (base+increment) total and set as new base; increment cleared to 0. */
    private boolean reviseTotal = true;

    private LocalDate effectiveFrom;
    private String remarks;

    public String getEmpCode() { return empCode; }
    public void setEmpCode(String empCode) { this.empCode = empCode; }

    public List<String> getEmpCodes() { return empCodes; }
    public void setEmpCodes(List<String> empCodes) { this.empCodes = empCodes; }

    public boolean isApplyToAll() { return applyToAll; }
    public void setApplyToAll(boolean applyToAll) { this.applyToAll = applyToAll; }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public BigDecimal getNewBaseSalary() { return newBaseSalary; }
    public void setNewBaseSalary(BigDecimal newBaseSalary) { this.newBaseSalary = newBaseSalary; }

    public BigDecimal getNewIncrement() { return newIncrement; }
    public void setNewIncrement(BigDecimal newIncrement) { this.newIncrement = newIncrement; }

    public BigDecimal getPercentIncrease() { return percentIncrease; }
    public void setPercentIncrease(BigDecimal percentIncrease) { this.percentIncrease = percentIncrease; }

    public BigDecimal getAddAmount() { return addAmount; }
    public void setAddAmount(BigDecimal addAmount) { this.addAmount = addAmount; }

    public boolean isReviseTotal() { return reviseTotal; }
    public void setReviseTotal(boolean reviseTotal) { this.reviseTotal = reviseTotal; }

    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
}
