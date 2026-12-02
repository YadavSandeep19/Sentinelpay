package com.sentinelpay.sentinelpay.repository;

import com.sentinelpay.sentinelpay.model.BankEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface BankEventRepository extends JpaRepository<BankEvent, Long> {
    List<BankEvent> findAllByOrderByUserIdAscEventTimeAsc();

    List<BankEvent> findByUserIdAndEventTimeBetweenOrderByEventTimeAsc(Long userId, LocalDateTime from, LocalDateTime to);

    // live mode (events coming from the mini-bank)
    List<BankEvent> findByUserIdAndScenarioAndEventTimeBetweenOrderByEventTimeAscIdAsc(
            Long userId, String scenario, LocalDateTime from, LocalDateTime to);

    List<BankEvent> findTop25ByScenarioOrderByIdDesc(String scenario);

    List<BankEvent> findTop50ByScenarioAndIdGreaterThanOrderByIdAsc(String scenario, Long id);
}
