package com.sentinelpay.sentinelpay.repository;

import com.sentinelpay.sentinelpay.model.BankSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankSessionRepository extends JpaRepository<BankSession, Long> {
}