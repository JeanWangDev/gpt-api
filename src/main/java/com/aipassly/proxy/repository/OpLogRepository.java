package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.OpLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OpLogRepository extends JpaRepository<OpLog, Long> {

    @Query("select l from OpLog l where (:kw is null or :kw = '' "
            + "or l.operator like concat('%', :kw, '%') "
            + "or l.target like concat('%', :kw, '%') "
            + "or l.detail like concat('%', :kw, '%')) order by l.id desc")
    Page<OpLog> search(@Param("kw") String kw, Pageable pageable);
}
