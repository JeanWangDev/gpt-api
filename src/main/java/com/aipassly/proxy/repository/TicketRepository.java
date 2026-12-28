package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.Ticket;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    long countByStatus(String status);

    long countByStatusIn(List<String> statuses);

    List<Ticket> findByMemberIdOrderByIdDesc(Long memberId);

    long countByMemberIdAndStatusIn(Long memberId, List<String> statuses);

    @Query("select o from Ticket o where (:kw is null or :kw = '' "
            + "or o.ticketNo like concat('%', :kw, '%') "
            + "or o.memberEmail like concat('%', :kw, '%') "
            + "or o.title like concat('%', :kw, '%')) "
            + "and (:status is null or :status = '' or o.status = :status) "
            + "and (:type is null or :type = '' or o.type = :type) "
            + "order by case when o.status = 'OPEN' then 0 when o.status = 'PROCESSING' then 1 else 2 end, "
            + "o.id desc")
    Page<Ticket> search(@Param("kw") String kw,
                        @Param("status") String status,
                        @Param("type") String type,
                        Pageable pageable);
}
