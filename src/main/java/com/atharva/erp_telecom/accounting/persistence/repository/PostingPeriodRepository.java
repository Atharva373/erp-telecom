package com.atharva.erp_telecom.accounting.persistence.repository;

import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface PostingPeriodRepository extends JpaRepository<PostingPeriodEntity, Long> {

    Optional<PostingPeriodEntity> findByCompany_CompanyCodeAndFiscalYearAndPostingPeriod(
            String companyCode,
            Integer fiscalYear,
            Integer postingPeriod
    );

    List<PostingPeriodEntity> findByCompany_CompanyCodeAndFiscalYear(
            String companyCode,
            Integer fiscalYear
    );

    List<PostingPeriodEntity> findByCompany_CompanyCodeAndStatus(
            String companyCode,
            PeriodStatus status
    );

    // JOIN FETCH loads the company in the same query: the scheduled PostingBoundaryMonitorJob reads
    // period.getCompany().getCompanyCode() after the repository call returns, when there is no open
    // Hibernate session any more, so a lazy company proxy would throw LazyInitializationException.
    @Query("""
    SELECT p FROM PostingPeriodEntity p
    JOIN FETCH p.company
    WHERE p.periodStart <= :now
      AND (p.periodEnd IS NULL OR p.periodEnd >= :now)
    """)
    List<PostingPeriodEntity> findRelevantPeriods(@Param("now") LocalDateTime now);



    @Query("""
    SELECT p FROM PostingPeriodEntity p
    WHERE p.company.companyCode = :companyCode
      AND :eventDate BETWEEN p.periodStart AND p.periodEnd
    """)
    Optional<PostingPeriodEntity> findPeriodForDate(
            @Param("companyCode") String companyCode,
            @Param("eventDate") LocalDate eventDate
    );


    @Query("""
    SELECT p FROM PostingPeriodEntity p
    WHERE p.periodStart <= :today
      AND p.periodEnd >= :today
""")
    List<PostingPeriodEntity> findActivePeriods(@Param("today") LocalDate today);


    @Query("""
    SELECT p FROM PostingPeriodEntity p
    WHERE p.periodEnd < :today
""")
    // periodEnd is a LocalDateTime column, so the parameter must be LocalDateTime too (callers pass the
    // start of today). A LocalDate here made the 5-minute soft-close job fail on every run.
    List<PostingPeriodEntity> findEligibleForSoftClose(
            @Param("today") LocalDateTime today
    );

    @Query("""
    SELECT p FROM PostingPeriodEntity p
    WHERE p.periodEnd < :cutoffDate
""")
    // Same LocalDateTime rule as findEligibleForSoftClose.
    List<PostingPeriodEntity> findEligibleForHardLock(
            @Param("cutoffDate") LocalDateTime cutoffDate
    );


    @Query("""
    SELECT p FROM PostingPeriodEntity p
    WHERE p.company.companyCode = :companyCode
      AND p.periodStart <= :eventDate
      AND p.periodEnd >= :eventDate
""")
    // periodStart/periodEnd are LocalDateTime columns, so the parameter must be a LocalDateTime too:
    // Hibernate 6 rejects a LocalDate argument here ("did not match parameter type").
    PostingPeriodEntity getRequiredPeriod(@Param("companyCode") String companyCode, @Param("eventDate") LocalDateTime eventDate);

    // Optional<PostingPeriodEntity> findByCompanyIdAndFiscalYearAndPeriod(Long companyId, Integer fiscalYear, Integer period);
}
