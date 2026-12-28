package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.SmsNumber;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface SmsNumberRepository extends JpaRepository<SmsNumber, Long> {

    long countByStatus(String status);

    long countByTypeAndStatus(String type, String status);

    /** 号成本合计（毛利报表基础数据） */
    @Query("select coalesce(sum(s.cost),0) from SmsNumber s")
    BigDecimal sumCost();

    @Query("select coalesce(sum(s.cost),0) from SmsNumber s where s.createdAt >= :start and s.createdAt < :end")
    BigDecimal sumCostBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    List<SmsNumber> findByMemberId(Long memberId);

    /** 待处理的一次性号：超时没收到码要自动 cancel 退款 */
    @Query("select s from SmsNumber s where s.type = 'ONE_TIME' and s.status in ('PENDING','ACTIVE') and s.expireAt < :now")
    List<SmsNumber> findTimeoutOneTime(@Param("now") LocalDateTime now);

    /** 到期租用号 */
    @Query("select s from SmsNumber s where s.type = 'RENTAL' and s.status in ('ACTIVE','CODE_RECEIVED') and s.expireAt < :now")
    List<SmsNumber> findExpiredRental(@Param("now") LocalDateTime now);

    /** 即将到期的租用号：续租提醒窗口，过期就回收不回来了 */
    @Query("select s from SmsNumber s where s.type = 'RENTAL' and s.status in ('ACTIVE','CODE_RECEIVED') "
            + "and s.expireAt >= :now and s.expireAt <= :until order by s.expireAt asc")
    List<SmsNumber> findExpiring(@Param("now") LocalDateTime now, @Param("until") LocalDateTime until);

    /** 挑一个可用号码：优先租用号（二次验证能力更强），没有就给一次性号 */
    @Query("select s from SmsNumber s where s.status = 'ACTIVE' and (s.expireAt is null or s.expireAt > :now) "
            + "order by case when s.type = 'RENTAL' then 0 else 1 end, s.id asc")
    List<SmsNumber> pickAvailable(@Param("now") LocalDateTime now, Pageable pageable);

    /** 按类型挑可用号码：一次性套餐只给一次性号，别把贵租号搭进去 */
    @Query("select s from SmsNumber s where s.status = 'ACTIVE' and s.type = :type "
            + "and s.emailBoxId is null "
            + "and (s.expireAt is null or s.expireAt > :now) order by s.id asc")
    List<SmsNumber> pickAvailableByType(@Param("type") String type,
                                        @Param("now") LocalDateTime now,
                                        Pageable pageable);

    @Query("select s from SmsNumber s where (:kw is null or :kw = '' "
            + "or s.phone like concat('%', :kw, '%') "
            + "or s.providerOrderId like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or s.status = :status) "
            + "and (:type is null or :type = '' or s.type = :type) "
            + "and (:provider is null or :provider = '' or s.provider = :provider) "
            + "order by s.id desc")
    Page<SmsNumber> search(@Param("kw") String kw,
                           @Param("status") String status,
                           @Param("type") String type,
                           @Param("provider") String provider,
                           Pageable pageable);
}
