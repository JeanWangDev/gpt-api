package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.EmailDomain;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EmailDomainRepository extends JpaRepository<EmailDomain, Long> {

    long countByStatus(String status);

    List<EmailDomain> findByStatusOrderByIdAsc(String status);

    /** 可开号的域名：状态正常且未超当日限额 */
    @Query("select d from EmailDomain d where d.status = 'ACTIVE' and d.todayCount < d.dailyLimit order by d.todayCount asc, d.id asc")
    List<EmailDomain> pickable();

    boolean existsByDomain(String domain);

    @Query("select d from EmailDomain d where (:kw is null or :kw = '' or d.domain like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or d.status = :status) order by d.id desc")
    List<EmailDomain> search(@Param("kw") String kw, @Param("status") String status);
}
