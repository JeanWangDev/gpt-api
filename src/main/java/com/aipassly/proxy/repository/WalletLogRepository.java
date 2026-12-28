package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.WalletLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WalletLogRepository extends JpaRepository<WalletLog, Long> {

    List<WalletLog> findTop50ByMemberIdOrderByIdDesc(Long memberId);

    Page<WalletLog> findAllByOrderByIdDesc(Pageable pageable);
}
