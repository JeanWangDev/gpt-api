package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.AiAccount;
import com.aipassly.proxy.entity.PurchaseOrder;
import com.aipassly.proxy.entity.Supplier;
import com.aipassly.proxy.repository.AiAccountRepository;
import com.aipassly.proxy.repository.PurchaseOrderRepository;
import com.aipassly.proxy.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 供应商与采购。
 *
 * 现在没有开放接口，走「人工代购 + 到货入库」：运营在上游下单拿到账号文本，
 * 回后台建采购单、粘贴到货内容，系统自动按品类写进账号池。
 * 接口开通后只需在 receive 前面接一个自动拉单，其余不动。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SupplierService {

    private final SupplierRepository supplierRepo;
    private final PurchaseOrderRepository poRepo;
    private final AiAccountRepository accountRepo;
    private final CryptoUtil crypto;
    private final OpLogService opLog;

    /* ---------------- 供应商 ---------------- */

    public List<Supplier> suppliers() {
        return supplierRepo.findAllByOrderByIdAsc();
    }

    @Transactional
    public Supplier saveSupplier(Supplier req) {
        if (req.getCode() == null || req.getCode().isBlank()) {
            throw new BizException("供应商编码不能为空");
        }
        Supplier s = req.getId() == null ? new Supplier()
                : supplierRepo.findById(req.getId()).orElseThrow(() -> new BizException("供应商不存在"));
        supplierRepo.findByCode(req.getCode()).ifPresent(other -> {
            if (!other.getId().equals(s.getId())) {
                throw new BizException("供应商编码已存在");
            }
        });
        s.setCode(req.getCode().trim().toLowerCase());
        s.setName(req.getName());
        s.setSiteUrl(req.getSiteUrl());
        s.setMode(req.getMode() == null ? "MANUAL" : req.getMode());
        s.setApiBase(req.getApiBase());
        if (req.getApiKeyEnc() != null && !req.getApiKeyEnc().isBlank()) {
            s.setApiKeyEnc(crypto.encrypt(req.getApiKeyEnc()));
        }
        if (req.getBalance() != null) {
            s.setBalance(req.getBalance());
        }
        if (req.getMarkupRate() != null) {
            s.setMarkupRate(req.getMarkupRate());
        }
        s.setContact(req.getContact());
        s.setStatus(req.getStatus() == null ? "ON" : req.getStatus());
        s.setRemark(req.getRemark());
        Supplier saved = supplierRepo.save(s);
        opLog.log("SUPPLIER_SAVE", "supplier:" + saved.getCode(), saved.getName());
        return saved;
    }

    @Transactional
    public void deleteSupplier(Long id) {
        Supplier s = supplierRepo.findById(id).orElseThrow(() -> new BizException("供应商不存在"));
        supplierRepo.delete(s);
        opLog.log("SUPPLIER_DELETE", "supplier:" + s.getCode(), s.getName());
    }

    /** 供应商余额变动（我们往里面充值/扣款） */
    @Transactional
    public Supplier topupBalance(Long id, BigDecimal delta) {
        Supplier s = supplierRepo.findById(id).orElseThrow(() -> new BizException("供应商不存在"));
        BigDecimal before = s.getBalance() == null ? BigDecimal.ZERO : s.getBalance();
        s.setBalance(before.add(delta));
        supplierRepo.save(s);
        opLog.log("SUPPLIER_BALANCE", "supplier:" + s.getCode(), "余额 " + before + " -> " + s.getBalance());
        return s;
    }

    /* ---------------- 采购单 ---------------- */

    public Page<PurchaseOrder> pagePurchase(String status, String category, int page, int size) {
        return poRepo.search(status, category, PageRequest.of(Math.max(page - 1, 0), size));
    }

    @Transactional
    public PurchaseOrder createPurchase(PurchaseOrder req) {
        if (req.getQty() == null || req.getQty() <= 0) {
            throw new BizException("数量必须大于 0");
        }
        PurchaseOrder po = new PurchaseOrder();
        po.setOrderNo("PU" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmmss"))
                + UUID.randomUUID().toString().substring(0, 4));
        if (req.getSupplierId() != null) {
            Supplier s = supplierRepo.findById(req.getSupplierId())
                    .orElseThrow(() -> new BizException("供应商不存在"));
            po.setSupplierId(s.getId());
            po.setSupplierName(s.getName());
        }
        po.setSku(req.getSku());
        po.setCategory(req.getCategory() == null ? "GMAIL" : req.getCategory().toUpperCase());
        po.setQty(req.getQty());
        po.setUnitCost(req.getUnitCost() == null ? BigDecimal.ZERO : req.getUnitCost());
        po.setAmount(po.getUnitCost().multiply(BigDecimal.valueOf(po.getQty())));
        po.setStatus("WAIT");
        po.setNote(req.getNote());
        PurchaseOrder saved = poRepo.save(po);
        opLog.log("PURCHASE_CREATE", "po:" + saved.getOrderNo(),
                saved.getSku() + " x" + saved.getQty() + " 成本 " + saved.getAmount());
        return saved;
    }

    /**
     * 到货入库：粘贴上游交付的账号文本（一行一个，格式 email,password），
     * 按品类写进账号池，采购单置 DONE。
     */
    @Transactional
    public Map<String, Object> receive(Long poId, String deliveredText) {
        PurchaseOrder po = poRepo.findById(poId).orElseThrow(() -> new BizException("采购单不存在"));
        if ("DONE".equals(po.getStatus())) {
            throw new BizException("该采购单已入库");
        }
        if (!"CHATGPT".equals(po.getCategory())) {
            if (deliveredText == null || deliveredText.isBlank()) {
                throw new BizException("请粘贴到货的账号内容，一行一个「邮箱,密码」");
            }
            List<AiAccount> list = new ArrayList<>();
            int invalid = 0;
            for (String line : deliveredText.split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) {
                    continue;
                }
                String[] c = t.split("[,，\\t|]|\\s{2,}");
                if (c.length < 2 || c[0].isBlank() || c[1].isBlank()) {
                    invalid++;
                    continue;
                }
                AiAccount a = new AiAccount();
                a.setEmail(c[0].trim());
                a.setPasswordEnc(crypto.encrypt(c[1].trim()));
                a.setCategory(po.getCategory());
                a.setAccountType("PRIVATE");
                a.setStatus("AVAILABLE");
                a.setSupplier(po.getSupplierName());
                a.setCost(po.getUnitCost());
                a.setRemark("采购单 " + po.getOrderNo());
                list.add(a);
            }
            if (list.isEmpty()) {
                throw new BizException("没有解析到有效账号，格式应为「邮箱,密码」");
            }
            accountRepo.saveAll(list);
            po.setReceivedQty(list.size());
            po.setDeliveredTextEnc(crypto.encrypt(deliveredText));
            po.setStatus("DONE");
            po.setReceivedAt(LocalDateTime.now());
            poRepo.save(po);

            // 扣供应商余额
            if (po.getSupplierId() != null) {
                supplierRepo.findById(po.getSupplierId()).ifPresent(s -> {
                    BigDecimal bal = s.getBalance() == null ? BigDecimal.ZERO : s.getBalance();
                    s.setBalance(bal.subtract(po.getAmount()));
                    supplierRepo.save(s);
                });
            }
            opLog.log("PURCHASE_RECEIVE", "po:" + po.getOrderNo(),
                    "入库 " + list.size() + " 条 / " + po.getCategory() + (invalid > 0 ? "，跳过格式错误 " + invalid + " 行" : ""));
            return Map.of("received", list.size(), "skipped", invalid, "category", po.getCategory());
        }

        // 代充类不产生账号库存，只记支出
        po.setStatus("DONE");
        po.setReceivedAt(LocalDateTime.now());
        po.setReceivedQty(po.getQty());
        if (deliveredText != null && !deliveredText.isBlank()) {
            po.setDeliveredTextEnc(crypto.encrypt(deliveredText));
        }
        poRepo.save(po);
        if (po.getSupplierId() != null) {
            supplierRepo.findById(po.getSupplierId()).ifPresent(s -> {
                BigDecimal bal = s.getBalance() == null ? BigDecimal.ZERO : s.getBalance();
                s.setBalance(bal.subtract(po.getAmount()));
                supplierRepo.save(s);
            });
        }
        opLog.log("PURCHASE_RECEIVE", "po:" + po.getOrderNo(), "代充采购完成 " + po.getQty() + " 单");
        return Map.of("received", po.getQty(), "skipped", 0, "category", po.getCategory());
    }

    @Transactional
    public PurchaseOrder cancelPurchase(Long poId) {
        PurchaseOrder po = poRepo.findById(poId).orElseThrow(() -> new BizException("采购单不存在"));
        if ("DONE".equals(po.getStatus())) {
            throw new BizException("已入库的采购单不能取消");
        }
        po.setStatus("CANCELLED");
        poRepo.save(po);
        return po;
    }
}
