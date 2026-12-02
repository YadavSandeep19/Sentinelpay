package com.sentinelpay.sentinelpay.repository;

import com.sentinelpay.sentinelpay.model.BankSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BankSessionRepository extends JpaRepository<BankSession, Long> {

    // live mode
    List<BankSession> findTop20ByScenarioOrderByIdDesc(String scenario);

    Optional<BankSession> findTopByUserIdAndScenarioOrderByEndTimeDesc(Long userId, String scenario);
}
