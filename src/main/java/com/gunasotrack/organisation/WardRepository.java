package com.gunasotrack.organisation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WardRepository extends JpaRepository<Ward, Long> {

    Optional<Ward> findByWardNo(int wardNo);

    boolean existsByWardNo(int wardNo);

    List<Ward> findAllByOrderByWardNoAsc();
}
