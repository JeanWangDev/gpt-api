package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.AiAccount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface AiAccountRepository extends JpaRepository<AiAccount, Long> {

    long countByStatus(String status);

    long countByExpireAtBetween(LocalDateTime start, LocalDateTime end);

    List<AiAccount> findByBuyerId(Long buyerId);

    /** 从可用池里按"调用量最少"挑一个，做简单负载均衡 */
    @Query("select a from AiAccount a where a.status = 'AVAILABLE' "
            + "and (:type is null or a.accountType = :type) "
            + "and (a.expireAt is null or a.expireAt > :now) "
            + "order by a.todayCalls asc, a.id asc")
    List<AiAccount> pickAvailable(@Param("type") String type, @Param("now") LocalDateTime now, Pageable pageable);

    @Query("select a from AiAccount a where (:kw is null or :kw = '' "
            + "or a.email like concat('%', :kw, '%') "
            + "or a.buyerEmail like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or a.status = :status) "
            + "and (:type is null or :type = '' or a.accountType = :type) "
            + "and (:region is null or :region = '' or a.region = :region) "
            + "and (:category is null or :category = '' or a.category = :category) "
            + "order by a.id desc")
    Page<AiAccount> search(@Param("kw") String kw,
                           @Param("status") String status,
                           @Param("type") String type,
                           @Param("region") String region,
                           @Param("category") String category,
                           Pageable pageable);

    /** 按品类挑一个可用账号（库存发放用） */
    @Query("select a from AiAccount a where a.status = 'AVAILABLE' "
            + "and a.category = :category "
            + "and (a.expireAt is null or a.expireAt > :now) "
            + "order by a.id asc")
    List<AiAccount> pickByCategory(@Param("category") String category,
                                   @Param("now") LocalDateTime now,
                                   Pageable pageable);

    long countByCategoryAndStatus(String category, String status);

    /** 该订单发放出去的账号（退款回收用） */
    java.util.List<AiAccount> findByOrderId(Long orderId);
}
