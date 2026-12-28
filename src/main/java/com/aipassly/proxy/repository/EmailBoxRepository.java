package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.EmailBox;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface EmailBoxRepository extends JpaRepository<EmailBox, Long> {

    long countByStatus(String status);

    long countByDomainIdAndStatus(Long domainId, String status);

    long countByCreatedAtAfter(LocalDateTime time);

    /** 今日交付量（看板用） */
    long countByMemberIdIsNotNullAndDeliveredAtAfter(LocalDateTime time);

    List<EmailBox> findByMemberId(Long memberId);

    boolean existsByAddress(String address);

    /** 该订单是否已经交付过凭据（防重复发） */
    boolean existsByOrderId(Long orderId);

    /** 该订单交付出去的邮箱（退款回收用） */
    List<EmailBox> findByOrderId(Long orderId);

    /** 取一个未使用的邮箱（按 id 升序，先入先出，避免老库存烂账） */
    @Query("select e from EmailBox e where e.status = 'UNUSED' order by e.id asc")
    List<EmailBox> pickUnused(Pageable pageable);

    @Query("select e from EmailBox e where (:kw is null or :kw = '' "
            + "or e.address like concat('%', :kw, '%') "
            + "or e.memberEmail like concat('%', :kw, '%') "
            + "or e.phone like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or e.status = :status) "
            + "and (:domainId is null or e.domainId = :domainId) "
            + "order by e.id desc")
    Page<EmailBox> search(@Param("kw") String kw,
                          @Param("status") String status,
                          @Param("domainId") Long domainId,
                          Pageable pageable);

    @Query("select e from EmailBox e where e.status in ('DELIVERED','BOUND') and e.deliveredAt < :before")
    List<EmailBox> findDeliveredBefore(@Param("before") LocalDateTime before);
}
