package com.gunasotrack.report;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.report.ReportRows.Average;
import com.gunasotrack.report.ReportRows.Compliance;
import com.gunasotrack.report.ReportRows.Count;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Dashboard and report figures as aggregation queries (brief §12.4: GROUP BY in the database, never all rows in
 * Java). Every query takes a department scope: {@code all = true} for admins and the auditor, otherwise only
 * {@code departmentIds} (a department head's own). {@code wardId} is optional (null = every ward).
 *
 * <p>Periods are [from, to): from included, to not.
 */
public interface ReportQueries extends Repository<Complaint, Long> {

    String SCOPE = " (:all = true or c.department.id in :departmentIds) and (:wardId is null or c.ward.id = :wardId) ";

    // ---------------------------------------------------------------- counts

    @Query("select count(c) from Complaint c where c.createdAt >= :from and c.createdAt < :to and" + SCOPE)
    long countReceived(@Param("from") Instant from, @Param("to") Instant to, @Param("all") boolean all,
                       @Param("departmentIds") Collection<Long> departmentIds, @Param("wardId") Long wardId);

    @Query("select count(c) from Complaint c where c.resolvedAt >= :from and c.resolvedAt < :to and" + SCOPE)
    long countResolved(@Param("from") Instant from, @Param("to") Instant to, @Param("all") boolean all,
                       @Param("departmentIds") Collection<Long> departmentIds, @Param("wardId") Long wardId);

    // ---------------------------------------------------------------- SLA compliance (of complaints resolved)

    @Query("""
            select new com.gunasotrack.report.ReportRows$Compliance(d.id, d.name,
                   sum(case when c.slaStatus = com.gunasotrack.sla.SlaStatus.MET then 1 else 0 end), count(c))
              from Complaint c join c.department d
             where c.resolvedAt >= :from and c.resolvedAt < :to
               and c.slaStatus in (com.gunasotrack.sla.SlaStatus.MET, com.gunasotrack.sla.SlaStatus.MISSED) and"""
            + SCOPE + "group by d.id, d.name order by d.name")
    List<Compliance> complianceByDepartment(@Param("from") Instant from, @Param("to") Instant to,
                                            @Param("all") boolean all,
                                            @Param("departmentIds") Collection<Long> departmentIds,
                                            @Param("wardId") Long wardId);

    @Query("""
            select new com.gunasotrack.report.ReportRows$Compliance(w.id, concat('Ward No. ', str(w.wardNo)),
                   sum(case when c.slaStatus = com.gunasotrack.sla.SlaStatus.MET then 1 else 0 end), count(c))
              from Complaint c join c.ward w
             where c.resolvedAt >= :from and c.resolvedAt < :to
               and c.slaStatus in (com.gunasotrack.sla.SlaStatus.MET, com.gunasotrack.sla.SlaStatus.MISSED) and"""
            + SCOPE + "group by w.id, w.wardNo order by w.wardNo")
    List<Compliance> complianceByWard(@Param("from") Instant from, @Param("to") Instant to,
                                      @Param("all") boolean all,
                                      @Param("departmentIds") Collection<Long> departmentIds,
                                      @Param("wardId") Long wardId);

    // ---------------------------------------------------------------- time to fix (clock minutes)

    @Query("""
            select new com.gunasotrack.report.ReportRows$Average(d.id, d.name,
                   avg((c.resolvedAt - c.createdAt) by minute), count(c))
              from Complaint c join c.department d
             where c.resolvedAt >= :from and c.resolvedAt < :to and"""
            + SCOPE + "group by d.id, d.name order by d.name")
    List<Average> resolutionMinutesByDepartment(@Param("from") Instant from, @Param("to") Instant to,
                                                @Param("all") boolean all,
                                                @Param("departmentIds") Collection<Long> departmentIds,
                                                @Param("wardId") Long wardId);

    @Query("""
            select new com.gunasotrack.report.ReportRows$Average(w.id, concat('Ward No. ', str(w.wardNo)),
                   avg((c.resolvedAt - c.createdAt) by minute), count(c))
              from Complaint c join c.ward w
             where c.resolvedAt >= :from and c.resolvedAt < :to and"""
            + SCOPE + "group by w.id, w.wardNo order by w.wardNo")
    List<Average> resolutionMinutesByWard(@Param("from") Instant from, @Param("to") Instant to,
                                          @Param("all") boolean all,
                                          @Param("departmentIds") Collection<Long> departmentIds,
                                          @Param("wardId") Long wardId);

    // ---------------------------------------------------------------- categories

    @Query("""
            select new com.gunasotrack.report.ReportRows$Count(k.id, k.name, count(c))
              from Complaint c join c.category k
             where c.createdAt >= :from and c.createdAt < :to and"""
            + SCOPE + "group by k.id, k.name order by count(c) desc, k.name")
    List<Count> topCategories(@Param("from") Instant from, @Param("to") Instant to, @Param("all") boolean all,
                              @Param("departmentIds") Collection<Long> departmentIds, @Param("wardId") Long wardId,
                              Limit limit);

    // ---------------------------------------------------------------- satisfaction (feedback given in the period)

    @Query("""
            select new com.gunasotrack.report.ReportRows$Average(d.id, d.name, avg(f.rating * 1.0), count(f))
              from Feedback f join f.complaint c join c.department d
             where f.createdAt >= :from and f.createdAt < :to and"""
            + SCOPE + "group by d.id, d.name order by d.name")
    List<Average> satisfactionByDepartment(@Param("from") Instant from, @Param("to") Instant to,
                                           @Param("all") boolean all,
                                           @Param("departmentIds") Collection<Long> departmentIds,
                                           @Param("wardId") Long wardId);

    @Query("""
            select new com.gunasotrack.report.ReportRows$Average(w.id, concat('Ward No. ', str(w.wardNo)),
                   avg(f.rating * 1.0), count(f))
              from Feedback f join f.complaint c join c.ward w
             where f.createdAt >= :from and f.createdAt < :to and"""
            + SCOPE + "group by w.id, w.wardNo order by w.wardNo")
    List<Average> satisfactionByWard(@Param("from") Instant from, @Param("to") Instant to,
                                     @Param("all") boolean all,
                                     @Param("departmentIds") Collection<Long> departmentIds,
                                     @Param("wardId") Long wardId);

    // ---------------------------------------------------------------- workload (open cases now)

    /** Open cases per field staff member, for a department head's dashboard. */
    @Query("""
            select new com.gunasotrack.report.ReportRows$Count(s.id, s.fullName, count(c))
              from Complaint c join c.assignedStaff s
             where c.status in (com.gunasotrack.complaint.domain.ComplaintStatus.ASSIGNED,
                                com.gunasotrack.complaint.domain.ComplaintStatus.IN_PROGRESS,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ON_HOLD,
                                com.gunasotrack.complaint.domain.ComplaintStatus.REOPENED) and"""
            + SCOPE + "group by s.id, s.fullName order by count(c) desc, s.fullName")
    List<Count> openCasesPerStaff(@Param("all") boolean all, @Param("departmentIds") Collection<Long> departmentIds,
                                  @Param("wardId") Long wardId);

    // ---------------------------------------------------------------- critical list

    /**
     * The most overdue open cases (brief §12.4 "critical" list): the running deadline (first response until
     * someone responded, then the fix) has passed; on hold doesn't count. Oldest due time first.
     */
    @Query("""
            select c from Complaint c join fetch c.department join fetch c.ward
             where c.status in (com.gunasotrack.complaint.domain.ComplaintStatus.NEW,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ASSIGNED,
                                com.gunasotrack.complaint.domain.ComplaintStatus.IN_PROGRESS,
                                com.gunasotrack.complaint.domain.ComplaintStatus.REOPENED)
               and (case when c.firstRespondedAt is null then c.firstResponseDueAt else c.resolutionDueAt end) < :now
               and""" + SCOPE + """
             order by (case when c.firstRespondedAt is null then c.firstResponseDueAt else c.resolutionDueAt end), c.id
            """)
    List<Complaint> mostOverdue(@Param("now") Instant now, @Param("all") boolean all,
                                @Param("departmentIds") Collection<Long> departmentIds, @Param("wardId") Long wardId,
                                Limit limit);
}
