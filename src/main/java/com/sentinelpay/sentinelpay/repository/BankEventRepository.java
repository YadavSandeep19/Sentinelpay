package com.sentinelpay.sentinelpay.repository;

import com.sentinelpay.sentinelpay.model.BankEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface BankEventRepository extends JpaRepository<BankEvent, Long> {
    List<BankEvent> findAllByOrderByUserIdAscEventTimeAsc();

    List<BankEvent> findByUserIdAndEventTimeBetweenOrderByEventTimeAsc(Long userId, LocalDateTime from, LocalDateTime to);
}
