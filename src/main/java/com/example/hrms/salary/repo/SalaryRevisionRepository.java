package com.example.hrms.salary.repo;

import com.example.hrms.salary.domain.SalaryRevision;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SalaryRevisionRepository extends JpaRepository<SalaryRevision, Long> {

    List<SalaryRevision> findByTenantIdAndEmpCodeOrderByEffectiveFromDescCreatedAtDesc(
            String tenantId, String empCode);

    List<SalaryRevision> findByTenantIdOrderByCreatedAtDesc(String tenantId);

    List<SalaryRevision> findByTenantIdAndBatchIdOrderByEmpCodeAsc(String tenantId, String batchId);

    Optional<SalaryRevision> findFirstByTenantIdAndEmpCodeOrderByEffectiveFromDescCreatedAtDesc(
            String tenantId, String empCode);

    @Query("SELECT r FROM SalaryRevision r WHERE r.tenantId = :tenantId " +
           "AND (:empCode IS NULL OR r.empCode = :empCode) " +
           "ORDER BY r.createdAt DESC")
    List<SalaryRevision> findRecent(@Param("tenantId") String tenantId,
                                    @Param("empCode") String empCode);
}
