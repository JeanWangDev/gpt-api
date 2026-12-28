package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.repository.PlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 套餐管理
 */
@Service
@RequiredArgsConstructor
public class PlanService {

    private final PlanRepository repo;
    private final OpLogService opLog;

    public List<Plan> list() {
        return repo.findAllByOrderBySortNoAscIdAsc();
    }

    public Plan get(Long id) {
        return repo.findById(id).orElseThrow(() -> new BizException("套餐不存在"));
    }

    @Transactional
    public Plan save(Plan plan) {
        if (plan.getCode() == null || plan.getCode().isBlank()) {
            throw new BizException("套餐编码不能为空");
        }
        repo.findByCode(plan.getCode()).ifPresent(p -> {
            if (plan.getId() == null || !p.getId().equals(plan.getId())) {
                throw new BizException("套餐编码已存在");
            }
        });
        boolean isNew = plan.getId() == null;
        Plan saved = repo.save(plan);
        opLog.log(isNew ? "CREATE" : "UPDATE", "plan:" + saved.getCode(), saved.getName());
        return saved;
    }

    @Transactional
    public void delete(Long id) {
        Plan p = get(id);
        repo.delete(p);
        opLog.log("DELETE", "plan:" + p.getCode(), p.getName());
    }

    @Transactional
    public Plan toggle(Long id) {
        Plan p = get(id);
        p.setStatus("ON".equals(p.getStatus()) ? "OFF" : "ON");
        repo.save(p);
        opLog.log("UPDATE", "plan:" + p.getCode(), "上下架 -> " + p.getStatus());
        return p;
    }
}
