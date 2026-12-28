package com.aipassly.proxy.repository;

import com.aipassly.proxy.entity.PurchaseOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

    @Query("select p from PurchaseOrder p where (:status is null or :status = '' or p.status = :status) "
            + "and (:category is null or :category = '' or p.category = :category) "
            + "order by p.id desc")
    Page<PurchaseOrder> search(@Param("status") String status,
                               @Param("category") String category,
                               Pageable pageable);
}
