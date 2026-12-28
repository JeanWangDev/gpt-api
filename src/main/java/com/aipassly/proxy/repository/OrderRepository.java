package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByOrderNo(String orderNo);

    long countByCreatedAtAfter(LocalDateTime time);

    long countByStatus(String status);

    @Query("select coalesce(sum(o.amount),0) from Order o where o.status = 'PAID'")
    BigDecimal sumPaidAmount();

    @Query("select coalesce(sum(o.amount),0) from Order o where o.status = 'PAID' and o.paidAt >= :start and o.paidAt < :end")
    BigDecimal sumPaidBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    List<Order> findByStatusAndPaidAtBetween(String status, LocalDateTime start, LocalDateTime end);

    List<Order> findByCreatedAtAfter(LocalDateTime time);

    /** 会员前台「我的订单」 */
    List<Order> findByMemberIdOrderByIdDesc(Long memberId);

    @Query("select o from Order o where (:kw is null or :kw = '' "
            + "or o.orderNo like concat('%', :kw, '%') "
            + "or o.memberEmail like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or o.status = :status) "
            + "order by o.id desc")
    Page<Order> search(@Param("kw") String kw, @Param("status") String status, Pageable pageable);
}
