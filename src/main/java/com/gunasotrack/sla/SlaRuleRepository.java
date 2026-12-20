package com.gunasotrack.sla;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SlaRuleRepository extends JpaRepository<SlaRule, Long> {

    /** The version in force now: the highest version number of the category. */
    Optional<SlaRule> findTopByCategoryIdOrderByVersionDesc(Long categoryId);

    /** Every version of a category, newest first, with the admin who created it. */
    @Query("""
            select r from SlaRule r left join fetch r.createdBy
             where r.category.id = :categoryId order by r.version desc
            """)
    List<SlaRule> findVersions(@Param("categoryId") Long categoryId);

    /** The version in force for every category, in one query. */
    @Query("""
            select r from SlaRule r left join fetch r.createdBy
             where r.version = (select max(r2.version) from SlaRule r2 where r2.category = r.category)
            """)
    List<SlaRule> findCurrentVersions();
}
