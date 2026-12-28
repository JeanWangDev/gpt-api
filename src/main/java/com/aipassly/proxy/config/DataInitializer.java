package com.aipassly.proxy.config;

import com.aipassly.proxy.common.CryptoUtil;
import com.aipassly.proxy.entity.AdminUser;
import com.aipassly.proxy.entity.EmailBox;
import com.aipassly.proxy.entity.EmailDomain;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.entity.Order;
import com.aipassly.proxy.entity.Plan;
import com.aipassly.proxy.entity.SmsNumber;
import com.aipassly.proxy.entity.Supplier;
import com.aipassly.proxy.entity.Ticket;
import com.aipassly.proxy.repository.AdminUserRepository;
import com.aipassly.proxy.repository.EmailBoxRepository;
import com.aipassly.proxy.repository.EmailDomainRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import com.aipassly.proxy.repository.OrderRepository;
import com.aipassly.proxy.repository.PlanRepository;
import com.aipassly.proxy.repository.SmsNumberRepository;
import com.aipassly.proxy.repository.SupplierRepository;
import com.aipassly.proxy.repository.TicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 首次启动初始化：超管 + 演示数据。
 * 演示数据只在对应表为空时插入，不会污染真实数据。
 *
 * 演示口径已按新产品形态重做：邮箱域名 / 邮箱库存 / 号码库存 / 三档套餐，
 * 不再生成接口密钥与调用日志。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RND = new SecureRandom();

    private final AdminUserRepository adminRepo;
    private final PlanRepository planRepo;
    private final SupplierRepository supplierRepo;
    private final MemberUserRepository memberRepo;
    private final OrderRepository orderRepo;
    private final EmailDomainRepository domainRepo;
    private final EmailBoxRepository boxRepo;
    private final SmsNumberRepository numberRepo;
    private final TicketRepository ticketRepo;
    private final PasswordEncoder encoder;
    private final CryptoUtil crypto;

    @Value("${app.default-admin.username}")
    private String adminName;

    @Value("${app.default-admin.password}")
    private String adminPass;

    @Override
    public void run(ApplicationArguments args) {
        initAdmin();
        initPlans();
        initSuppliers();
        initMembers();
        initDomains();
        initEmailBoxes();
        initNumbers();
        initOrders();
        initTickets();
        log.info("初始化完成，后台账号：{} / {}", adminName, adminPass);
    }

    private void initAdmin() {
        if (adminRepo.count() > 0) {
            return;
        }
        AdminUser admin = new AdminUser();
        admin.setUsername(adminName);
        admin.setPassword(encoder.encode(adminPass));
        admin.setNickname("超级管理员");
        admin.setRole("SUPER");
        admin.setStatus(1);
        adminRepo.save(admin);
    }

    /**
     * 套餐目录：按「ChatGPT 会员档位 + 账号形态」建，会员在前台一眼能看出买的是哪一档。
     * <p>
     * 幂等：按 code upsert。已存在的只刷新名称/档位/形态/说明/排序，<b>不动你改过的价格、天数、上下架状态</b>。
     */
    private void initPlans() {
        // 老编码迁移：订单里只存 planId，改 code 不影响历史订单。
        // 必须放在 upsert 之前，否则目标编码已被创建、迁移会直接跳过，留下重复档位。
        migratePlanCode("active_once", "plus_once");
        migratePlanCode("rental_7d", "plus_7d");
        migratePlanCode("rental_30d", "plus_30d");
        migratePlanCode("plus_30d_shared", "plus_shared");
        migratePlanCode("go_30d_shared", "go_shared");

        // 商品口径：卖的是「已开通会员的成品号」，账号和套餐一体交付；
        // 共享位按月拼车，不拆成"30 天共享"这种卖法。
        upsertPlan("plus_30d", "ChatGPT Plus · 成品号 30 天", "PLUS", "PRIVATE", "RENTAL", 30, "129.00", 1, 10,
                "已开好 Plus 的独享号，交付邮箱 + 密码，登录就是 Plus；30 天内二次验证码随时来取");
        upsertPlan("go_30d", "ChatGPT Go · 成品号 30 天", "GO", "PRIVATE", "RENTAL", 30, "49.00", 1, 50,
                "已开好 Go 的独享号，交付邮箱 + 密码，登录即用；30 天内可反复取验证码");

        upsertPlan("pro_30d", "ChatGPT Pro · 成品号 30 天", "PRO", "PRIVATE", "RENTAL", 30, "399.00", 1, 70,
                "已开好 Pro 的独享号，官方 $200/月 那一档，交付邮箱 + 密码，登录就是 Pro；30 天内可反复取验证码");
        // 官网口径的档位定位与功能拆解（内容取自 chatgpt.com/pricing，便于会员端按官网样子展示）
        applyRich("go_30d", "享受更多使用额度", "8.00", String.join("\n",
                "包含免费版的全部功能，以及：",
                "可发送更多使用工具的消息",
                "更多上传次数、更多图像生成次数",
                "更多语音对话额度",
                "更持久的记忆，上下文 54K",
                "可用项目、任务、自定义 GPT",
                "日均文字对话不限量（受防滥用规则约束）"));
        applyRich("plus_30d", "借助更强大的智能完成更多任务", "20.00", String.join("\n",
                "包含 Go 的全部功能，以及：",
                "包括 GPT-6.3 在内的高级推理模型",
                "更高的消息发送和文件上传额度",
                "生成更复杂、更精准的图像",
                "更高的深度研究使用额度",
                "更大的记忆容量，上下文 256K",
                "可创建更多项目和定时任务",
                "桌面端 / 网页端 / 移动端更高的 Codex 额度",
                "智能体可跨应用和文件执行操作",
                "支持实时视频的语音对话",
                "无广告"));
        applyRich("pro_30d", "有效提升工作效率", "100.00", String.join("\n",
                "包含 Plus 的全部功能，以及：",
                "3 档使用额度任你选择",
                "每周使用额度高于 Plus",
                "最强大的前沿 Pro 模型",
                "可更长时间连续使用 ChatGPT 和 Codex",
                "更快的图像生成速度",
                "最高的深度研究额度",
                "最大记忆容量，上下文 400K",
                "抢先体验新工具和模型",
                "每月最高 US$500 API 额度"));

        // 早期「只卖邮箱资源」的卖法与现在不一致：账号必须和套餐一起卖，这里下架（记录保留，随时可上架）
        disablePlan("mail_only");
        // 官方没有 7 天档，属于自己切段的包装，下架（数据保留，随时可恢复）
        disablePlan("plus_7d");
        // 只卖「官方档位 + 成品号」：首登一次 / 拼车位 这类形态全部下架
        disablePlan("plus_once");
        disablePlan("plus_shared");
        disablePlan("go_shared");

        initGoods();
    }

    /**
     * 新增品类：GPT 代充（人工充值到客户自己的号）+ 三类账号（Gmail / Outlook / Apple ID）。
     *
     * 货源口径（号小二，2026-12 实价，美元结算）：
     *   ChatGPT Plus $19.88 ≈ ¥132，Pro 5x $99.31 ≈ ¥661，Pro 20x $196 ≈ ¥1304。
     * 售价按 1.3 左右加价，账号类成本为占位值，采购时以后台实际单价为准。
     */
    private void initGoods() {
        upsertGoods("gpt_go_topup", "ChatGPT Go · 代充 30 天", "CHATGPT", "TOPUP",
                "79.00", "49.00", 30, 90, "8.00", "gpt-go-topup",
                "充值到你自己的 ChatGPT 账号，入门档最省，不换号",
                String.join("\n",
                        "充值到你的原账号，登录状态和历史对话全部保留",
                        "对应官方 US$8/月 的 Go 档",
                        "日均文字对话不限量，受防滥用规则约束",
                        "上下文 54K，可用项目、任务、自定义 GPT",
                        "Go 档可能显示广告",
                        "不支持已有订阅叠加，请等旧订阅到期后再下单"));

        upsertGoods("gpt_plus_topup", "ChatGPT Plus · 代充 30 天", "CHATGPT", "TOPUP",
                "169.00", "132.00", 30, 100, "20.00", "gpt-plus-topup",
                "充值到你自己的 ChatGPT 账号，不换号不换邮箱，30 天会员期",
                String.join("\n",
                        "充值到你的原账号，登录状态和历史对话全部保留",
                        "官方售价 US$20/月，含全部 Plus 权限",
                        "下单后 1 小时内开始处理，完成后订单页会提示",
                        "含 GPT-6.3 高级推理模型、深度研究、图像生成",
                        "桌面端 / 网页端 / 移动端 Codex 额度",
                        "不支持已有订阅叠加，请等旧订阅到期后再下单"));

        upsertGoods("gpt_pro5_topup", "ChatGPT Pro 5x · 代充 30 天", "CHATGPT", "TOPUP",
                "899.00", "661.00", 30, 110, "100.00", "gpt-pro5-topup",
                "官方 Pro 5x 档，充值到你自己的账号，适合个人高频使用",
                String.join("\n",
                        "充值到你的原账号，不换号",
                        "对应官方 US$100/月 的 Pro 5x 档",
                        "每周额度高于 Plus，Codex 无五小时限流",
                        "最强大的前沿 Pro 模型",
                        "最大记忆容量，上下文 400K",
                        "下单后 2 小时内开始处理"));

        upsertGoods("gpt_pro20_topup", "ChatGPT Pro 20x · 代充 30 天", "CHATGPT", "TOPUP",
                "1759.00", "1304.00", 30, 120, "200.00", "gpt-pro20-topup",
                "官方 Pro 20x 档，充值到你自己的账号，适合持续高强度任务",
                String.join("\n",
                        "充值到你的原账号，不换号",
                        "对应官方 US$200/月 的 Pro 20x 档",
                        "额度为 Pro 5x 的四倍，适合长时间连续跑 Codex",
                        "抢先体验新工具和模型",
                        "每月最高 US$500 API 额度",
                        "下单后 2 小时内开始处理"));

        upsertGoods("gmail_account", "Gmail 账号 · 独享", "GMAIL", "STOCK",
                "29.00", "18.00", 30, 200, null, "gmail-account",
                "全新注册的 Gmail 独享号，交付账号 + 密码，30 天质保",
                String.join("\n",
                        "独享账号，只发给你一个人",
                        "交付账号 + 密码，可直接登录",
                        "支持改密码、绑辅助邮箱",
                        "30 天内首次登录失败免费换号",
                        "建议登录后立即绑定你自己的手机或辅助邮箱"));

        upsertGoods("outlook_account", "Outlook 账号 · 独享", "OUTLOOK", "STOCK",
                "19.00", "9.00", 30, 210, null, "outlook-account",
                "可收发的 Outlook / Hotmail 独享号，适合注册各类海外服务",
                String.join("\n",
                        "独享账号，只发给你一个人",
                        "交付账号 + 密码，可直接登录",
                        "可用于注册 ChatGPT、微软系服务",
                        "30 天内首次登录失败免费换号"));

        upsertGoods("apple_id_us", "Apple ID · 美区", "APPLE_ID", "STOCK",
                "49.00", "25.00", 30, 300, null, "apple-id-us",
                "美区 Apple ID，可直接登录 App Store 下载美区应用",
                String.join("\n",
                        "美区账号，App Store 国家为 United States",
                        "仅用于 App Store 登录，不要登 iCloud",
                        "交付账号 + 密码 + 密保信息",
                        "30 天内首次登录失败免费换号"));

        upsertGoods("apple_id_ph", "Apple ID · 菲区", "APPLE_ID", "STOCK",
                "59.00", "30.00", 30, 310, null, "apple-id-ph",
                "菲律宾区 Apple ID，配合菲区礼品卡开 ChatGPT Plus 最省钱",
                String.join("\n",
                        "菲区账号，App Store 国家为 Philippines",
                        "菲区 Plus 内购 ₱999，全球最低价区间",
                        "仅用于 App Store 登录，不要登 iCloud",
                        "交付账号 + 密码 + 密保信息",
                        "30 天内首次登录失败免费换号"));
    }

    /** 商品（按品类落库）；已存在则只更新展示文案，不动价格与状态 */
    private void upsertGoods(String code, String name, String category, String fulfillMode,
                             String price, String cost, int days, int sortNo, String officialUsd,
                             String supplierSku, String tagline, String features) {
        Plan p = planRepo.findByCode(code).orElse(null);
        if (p == null) {
            p = new Plan();
            p.setCode(code);
            p.setPrice(new BigDecimal(price));
            p.setCost(new BigDecimal(cost));
            p.setDays(days);
            p.setConcurrent(1);
            p.setTokenQuota(0L);
            p.setDailyLimit(0);
            p.setStatus("ON");
            p.setType("ONCE");
        }
        p.setName(name);
        p.setCategory(category);
        p.setFulfillMode(fulfillMode);
        p.setProduct(productOf(code, category));
        p.setAccountMode("PRIVATE");
        p.setSupplierSku(supplierSku);
        p.setSortNo(sortNo);
        p.setTagline(tagline);
        p.setFeatures(features);
        if (officialUsd != null) {
            p.setOfficialUsd(new BigDecimal(officialUsd));
        }
        planRepo.save(p);
    }

    /**
     * 代充类商品的「档位」从编码推出来：不然后台会把 Plus 代充显示成「不含会员」，
     * 对账时一眼看不出这是哪一档。
     */
    private String productOf(String code, String category) {
        if (!"CHATGPT".equals(category)) {
            return "NONE";
        }
        if (code.contains("go")) {
            return "GO";
        }
        if (code.contains("plus")) {
            return "PLUS";
        }
        if (code.contains("pro")) {
            return "PRO";
        }
        return "PLUS";
    }

    /** 供应商初始数据：号小二（接口未开通前走人工采购 + 到货入库） */
    private void initSuppliers() {
        if (supplierRepo.count() > 0) {
            return;
        }
        Supplier s = new Supplier();
        s.setCode("haoxiaoer");
        s.setName("号小二");
        s.setSiteUrl("https://www.haoxiaoer.com");
        s.setMode("MANUAL");
        s.setContact("官网在线客服 / API 接入申请审核中");
        s.setBalance(new BigDecimal("0.00"));
        s.setMarkupRate(new BigDecimal("1.35"));
        s.setStatus("ON");
        s.setRemark("官方提供 API 接入（/supplier/apply?type=api），审核通过后可切自动下单；"
                + "当前人工采购：GPT 代充 USDT 结算，Plus $19.88 / Pro5x $99.31 / Pro20x $196");
        supplierRepo.save(s);
        log.info("已初始化供应商：号小二（人工采购模式）");
    }

    /** 老套餐编码迁移：订单只存 planId，改 code 不影响历史订单；目标已存在则不动 */
    private void migratePlanCode(String from, String to) {
        planRepo.findByCode(from).ifPresent(p -> {
            if (planRepo.findByCode(to).isPresent()) {
                return;
            }
            p.setCode(to);
            planRepo.save(p);
        });
    }

    /** 下架某档（不动价格和历史订单，只把状态置为 OFF） */
    private void disablePlan(String code) {
        planRepo.findByCode(code).ifPresent(p -> {
            if (!"OFF".equals(p.getStatus())) {
                p.setStatus("OFF");
                planRepo.save(p);
            }
        });
    }

    private void upsertPlan(String code, String name, String product, String accountMode,
                            String type, int days, String price, int concurrent, int sortNo, String desc) {
        Plan p = planRepo.findByCode(code).orElse(null);
        if (p == null) {
            p = new Plan();
            p.setCode(code);
            p.setPrice(new BigDecimal(price));
            p.setDays(days);
            p.setConcurrent(concurrent);
            p.setTokenQuota(0L);
            p.setDailyLimit(0);
            p.setStatus("ON");
        }
        p.setName(name);
        p.setProduct(product);
        p.setAccountMode(accountMode);
        p.setType(type);
        p.setDescription(desc);
        p.setSortNo(sortNo);
        // 老记录新增列后为 null，这里补齐，前端按品类分组才不会漏
        if (p.getCategory() == null) {
            p.setCategory("CHATGPT");
        }
        if (p.getFulfillMode() == null) {
            p.setFulfillMode("STOCK");
        }
        planRepo.save(p);
    }

    /** 写入官网口径的档位定位、官方月价、功能清单 */
    private void applyRich(String code, String tagline, String usd, String features) {
        planRepo.findByCode(code).ifPresent(p -> {
            p.setTagline(tagline);
            p.setOfficialUsd(new BigDecimal(usd));
            p.setFeatures(features);
            planRepo.save(p);
        });
    }

    private void initMembers() {
        if (memberRepo.count() > 0) {
            return;
        }
        String[] mails = {"kf001@qq.com", "user_lin@163.com", "tommy@gmail.com", "wx_8899@126.com",
                "abby@outlook.com", "chen_dev@qq.com", "nova@163.com", "lee_99@gmail.com"};
        Random rnd = new Random(11);
        List<MemberUser> list = new ArrayList<>();
        for (int i = 0; i < mails.length; i++) {
            MemberUser m = new MemberUser();
            m.setEmail(mails[i]);
            m.setPassword(encoder.encode("123456"));
            m.setNickname("客户" + (i + 1));
            m.setStatus(i == mails.length - 1 ? "DISABLED" : "ACTIVE");
            m.setBalance(new BigDecimal(50 + rnd.nextInt(900)));
            m.setExpireAt(LocalDateTime.now().plusDays(3 + rnd.nextInt(40)));
            list.add(m);
        }
        memberRepo.saveAll(list);
    }

    private void initDomains() {
        if (domainRepo.count() > 0) {
            return;
        }
        EmailDomain d1 = new EmailDomain();
        d1.setDomain("mail.aipassly.com");
        d1.setDailyLimit(30);
        d1.setTodayCount(7);
        d1.setSpfOk(true);
        d1.setDkimOk(true);
        d1.setRemark("主域名，已预热 45 天，收信正常");
        domainRepo.save(d1);

        EmailDomain d2 = new EmailDomain();
        d2.setDomain("inbox.aipassly.net");
        d2.setDailyLimit(20);
        d2.setTodayCount(2);
        d2.setWarmupDays(10);
        d2.setRemark("备用域名，预热中，限流减半");
        domainRepo.save(d2);
    }

    private void initEmailBoxes() {
        if (boxRepo.count() > 0) {
            return;
        }
        List<EmailDomain> domains = domainRepo.findAll();
        if (domains.isEmpty()) {
            return;
        }
        List<MemberUser> members = memberRepo.findAll();
        List<EmailBox> list = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            EmailDomain d = domains.get(i % domains.size());
            EmailBox b = new EmailBox();
            b.setAddress(rand(10) + "@" + d.getDomain());
            b.setPasswordEnc(crypto.encrypt(rand(12)));
            b.setDomainId(d.getId());
            b.setDomain(d.getDomain());
            if (i < 6) {
                // 前 6 个演示"已交付"
                b.setStatus("BOUND");
                MemberUser m = members.get(i % Math.max(members.size(), 1));
                b.setMemberId(m.getId());
                b.setMemberEmail(m.getEmail());
                b.setPhone("+1202555" + String.format("%04d", 3000 + i));
                b.setDeliveredAt(LocalDateTime.now().minusDays(i % 5).minusHours(i));
                b.setBoundAt(b.getDeliveredAt());
                b.setCodeFetchCount(i);
            } else {
                b.setStatus("UNUSED");
            }
            list.add(b);
        }
        boxRepo.saveAll(list);
    }

    private void initNumbers() {
        if (numberRepo.count() > 0) {
            return;
        }
        Random rnd = new Random(5);
        List<SmsNumber> list = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            SmsNumber n = new SmsNumber();
            boolean rental = i % 3 == 0;
            n.setType(rental ? "RENTAL" : "ONE_TIME");
            n.setProvider("MOCK");
            n.setProviderOrderId("MOCK-DEMO-" + (1000 + i));
            n.setPhone((rental ? "+1415555" : "+1202555") + String.format("%04d", 5000 + i));
            n.setCountry(i % 2 == 0 ? "US" : "GB");
            n.setProduct("openai");
            n.setStatus(i > 14 ? "EXPIRED" : "ACTIVE");
            n.setCost(rental ? new BigDecimal("36.00") : new BigDecimal("0.50"));
            n.setExpireAt(rental
                    ? LocalDateTime.now().plusDays(7 + rnd.nextInt(24))
                    : LocalDateTime.now().plusMinutes(20));
            list.add(n);
        }
        numberRepo.saveAll(list);
    }

    private void initOrders() {
        if (orderRepo.count() > 0) {
            return;
        }
        List<Plan> plans = planRepo.findAllByOrderBySortNoAscIdAsc();
        List<MemberUser> members = memberRepo.findAll();
        if (plans.isEmpty() || members.isEmpty()) {
            return;
        }
        Random rnd = new Random(3);
        List<Order> list = new ArrayList<>();
        for (int i = 0; i < 26; i++) {
            Plan p = plans.get(rnd.nextInt(plans.size()));
            MemberUser m = members.get(rnd.nextInt(members.size()));
            Order o = new Order();
            o.setOrderNo("PO" + System.currentTimeMillis() + String.format("%03d", i));
            o.setMemberId(m.getId());
            o.setMemberEmail(m.getEmail());
            o.setPlanId(p.getId());
            o.setPlanName(p.getName());
            o.setAmount(p.getPrice());
            o.setPayType(i % 3 == 0 ? "BALANCE" : "ALIPAY");
            String st = i < 18 ? "PAID" : (i % 2 == 0 ? "PENDING" : "REFUNDED");
            o.setStatus(st);
            LocalDateTime created = LocalDateTime.now().minusDays(rnd.nextInt(9)).minusHours(rnd.nextInt(20));
            o.setCreatedAt(created);
            if ("PAID".equals(st)) {
                o.setPaidAt(created.plusMinutes(2));
            }
            list.add(o);
        }
        orderRepo.saveAll(list);
    }

    /** 工单演示数据：让后台一进去就能看到真实的待处理队列和问题分布 */
    private void initTickets() {
        if (ticketRepo.count() > 0) {
            return;
        }
        List<MemberUser> members = memberRepo.findAll();
        if (members.isEmpty()) {
            return;
        }
        List<EmailBox> boxes = boxRepo.findAll();
        Random rnd = new Random(7);
        String[][] seeds = {
                {"CODE_FAIL", "注册时收不到验证码", "点了 3 次取码都没收到 OpenAI 的邮件，换号要加钱吗？", "OPEN", "URGENT"},
                {"NUMBER_DEAD", "号码提示已失效", "登录要二次验证，但号码一查就显示已失效，麻烦换一个", "PROCESSING", "URGENT"},
                {"LOGIN", "换手机后登录不上", "新设备登录要验证码，旧号码还能用吗？", "OPEN", "NORMAL"},
                {"REFUND", "重复下单想退一单", "刚才手滑买了两次一次性激活包，退一个，订单号在下面", "DONE", "NORMAL"},
                {"CODE_FAIL", "验证码邮件进了垃圾箱", "自己在网页邮箱里找到了，已解决，谢谢", "DONE", "NORMAL"},
                {"OTHER", "想看网关日志", "想知道我这单的号码是从哪个供应商拉的", "CLOSED", "NORMAL"},
        };
        List<Ticket> list = new ArrayList<>();
        for (int i = 0; i < seeds.length; i++) {
            MemberUser m = members.get(rnd.nextInt(members.size()));
            Ticket t = new Ticket();
            t.setTicketNo("TK" + System.currentTimeMillis() + String.format("%03d", i));
            t.setMemberId(m.getId());
            t.setMemberEmail(m.getEmail());
            t.setType(seeds[i][0]);
            t.setTitle(seeds[i][1]);
            t.setContent(seeds[i][2]);
            t.setStatus(seeds[i][3]);
            t.setPriority(seeds[i][4]);
            if (!boxes.isEmpty()) {
                EmailBox b = boxes.get(rnd.nextInt(boxes.size()));
                t.setEmailBoxId(b.getId());
                t.setPhone(b.getPhone());
            }
            LocalDateTime created = LocalDateTime.now().minusHours(i * 5L + 1);
            t.setCreatedAt(created);
            if (!"OPEN".equals(seeds[i][3])) {
                t.setHandler("客服小周");
                t.setHandledAt(created.plusMinutes(18));
                t.setReply("已核实并处理，请刷新凭据页查看新的号码。");
            }
            list.add(t);
        }
        ticketRepo.saveAll(list);
    }

    private String rand(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(ALPHABET.charAt(RND.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
