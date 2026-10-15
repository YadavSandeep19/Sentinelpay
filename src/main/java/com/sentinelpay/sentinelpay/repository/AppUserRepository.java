package com.sentinelpay.sentinelpay.repository;

import com.sentinelpay.sentinelpay.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {
}