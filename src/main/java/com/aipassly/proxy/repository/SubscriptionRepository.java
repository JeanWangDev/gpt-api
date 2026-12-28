package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    List<Subscription> findByMemberIdOrderByIdDesc(Long memberId);

    List<Subscription> findByStatusAndEndAtBefore(String status, LocalDateTime time);

    long countByStatus(String status);
}
