package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.MemberUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

public interface MemberUserRepository extends JpaRepository<MemberUser, Long> {

    Optional<MemberUser> findByEmail(String email);

    boolean existsByEmail(String email);

    long countByStatus(String status);

    long countByCreatedAtAfter(LocalDateTime time);

    long countByExpireAtBetween(LocalDateTime start, LocalDateTime end);

    @Query("select coalesce(sum(m.balance),0) from MemberUser m")
    BigDecimal sumBalance();

    @Query("select m from MemberUser m where (:kw is null or :kw = '' "
            + "or m.email like concat('%', :kw, '%') "
            + "or m.nickname like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or m.status = :status)")
    Page<MemberUser> search(@Param("kw") String kw, @Param("status") String status, Pageable pageable);
}
