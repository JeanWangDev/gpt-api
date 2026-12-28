package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.search.AndTerm;
import jakarta.mail.search.ComparisonTerm;
import jakarta.mail.search.FromStringTerm;
import jakarta.mail.search.OrTerm;
import jakarta.mail.search.ReceivedDateTerm;
import jakarta.mail.search.SearchTerm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 邮箱收信取码。
 *
 * 原理：catch-all 域名下所有地址的邮件都进同一个 IMAP 主邮箱，
 * 按收件人地址过滤最近若干封，抽 4–8 位数字当验证码。
 *
 * 必须做的小心机：
 *  1) 只扫最近 N 封（默认 20），不要全量遍历，几万封会卡死；
 *  2) 优先匹配出现 "code / verification / 验证码" 附近的数字，避免抓到订单号、IP、年份。
 */
@Slf4j
@Component
public class MailCodeReader {

    private static final Pattern CODE_NEAR_KEYWORD = Pattern.compile(
            "(?i)(?:verification\\s*code|security\\s*code|your\\s*code|验证码|校验码|代码)[^0-9]{0,24}(\\d{4,8})");
    private static final Pattern CODE_ANY = Pattern.compile("\\b(\\d{6})\\b");

    private final String host;
    private final int port;
    private final String user;
    private final String password;
    private final String folderName;
    private final int scanLimit;

    public MailCodeReader(@Value("${app.mail.imap-host:}") String host,
                          @Value("${app.mail.imap-port:993}") int port,
                          @Value("${app.mail.imap-user:}") String user,
                          @Value("${app.mail.imap-password:}") String password,
                          @Value("${app.mail.imap-folder:INBOX}") String folderName,
                          @Value("${app.mail.scan-limit:20}") int scanLimit) {
        this.host = host;
        this.port = port;
        this.user = user;
        this.password = password;
        this.folderName = folderName;
        this.scanLimit = scanLimit;
    }

    public boolean configured() {
        return host != null && !host.isBlank() && user != null && !user.isBlank();
    }

    /** 一封命中邮件 */
    public record MailCode(String code, String subject, String from, LocalDateTime receivedAt) {
    }

    /**
     * 拉某个地址最近的一封含验证码的邮件。
     * 找不到返回 null（业务层当"等待中"处理，前端轮询）。
     */
    public MailCode fetchLatest(String address) {
        if (!configured()) {
            throw new BizException("未配置 IMAP 收信（app.mail.imap-host / imap-user），无法自动取码");
        }
        Store store = null;
        Folder folder = null;
        try {
            Properties props = new Properties();
            props.put("mail.store.protocol", "imaps");
            props.put("mail.imaps.host", host);
            props.put("mail.imaps.port", String.valueOf(port));
            props.put("mail.imaps.ssl.enable", "true");
            props.put("mail.imaps.timeout", "10000");
            props.put("mail.imaps.connectiontimeout", "8000");

            Session session = Session.getInstance(props);
            store = session.getStore("imaps");
            store.connect(host, port, user, password);

            folder = store.getFolder(folderName);
            folder.open(Folder.READ_ONLY);

            // 只捞最近 N 封，按时间段 + 收件人过滤，服务端先筛一轮
            int total = folder.getMessageCount();
            if (total <= 0) {
                return null;
            }
            int start = Math.max(1, total - scanLimit + 1);
            Message[] recent = folder.getMessages(start, total);
            LocalDateTime since = LocalDateTime.now().minusHours(24);
            SearchTerm timeTerm = new ReceivedDateTerm(ComparisonTerm.GE,
                    Date.from(since.atZone(ZoneId.systemDefault()).toInstant()));

            // 从最新往回扫，命中即返回
            for (int i = recent.length - 1; i >= 0; i--) {
                Message m = recent[i];
                if (!timeTerm.match(m)) {
                    continue;
                }
                if (!toContains(m, address)) {
                    continue;
                }
                String subject = safe(m.getSubject());
                String body = extractText(m);
                String code = pickCode(body + "\n" + subject);
                if (code == null) {
                    continue;
                }
                LocalDateTime received = m.getReceivedDate() == null
                        ? LocalDateTime.now()
                        : LocalDateTime.ofInstant(m.getReceivedDate().toInstant(), ZoneId.systemDefault());
                String from = m.getFrom() != null && m.getFrom().length > 0 ? safe(m.getFrom()[0].toString()) : "";
                return new MailCode(code, subject, from, received);
            }
            return null;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("IMAP 取码失败 {}：{}", address, e.getMessage());
            throw new BizException("收信失败：" + e.getMessage());
        } finally {
            closeQuietly(folder, store);
        }
    }

    /** 收件人里是否包含目标地址（catch-all 下所有地址都投到同一个箱） */
    private boolean toContains(Message m, String address) {
        try {
            var to = m.getRecipients(Message.RecipientType.TO);
            if (to == null) {
                return false;
            }
            for (var a : to) {
                if (a != null && a.toString().toLowerCase().contains(address.toLowerCase())) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private String pickCode(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher near = CODE_NEAR_KEYWORD.matcher(text);
        if (near.find()) {
            return near.group(1);
        }
        Matcher any = CODE_ANY.matcher(text);
        return any.find() ? any.group(1) : null;
    }

    /** 只取纯文本正文，HTML 邮件先剥标签 */
    private String extractText(Message m) {
        try {
            Object content = m.getContent();
            if (content instanceof String s) {
                return stripHtml(s);
            }
            if (content instanceof jakarta.mail.Multipart mp) {
                List<String> parts = new ArrayList<>();
                collect(mp, parts);
                return String.join("\n", parts);
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    private void collect(jakarta.mail.Multipart mp, List<String> out) {
        try {
            for (int i = 0; i < mp.getCount(); i++) {
                var part = mp.getBodyPart(i);
                if (part.isMimeType("text/plain")) {
                    out.add(String.valueOf(part.getContent()));
                } else if (part.isMimeType("text/html")) {
                    out.add(stripHtml(String.valueOf(part.getContent())));
                } else if (part.getContent() instanceof jakarta.mail.Multipart inner) {
                    collect(inner, out);
                }
            }
        } catch (Exception ignored) {
            // 单个 part 解析失败不影响整体取码
        }
    }

    private String stripHtml(String html) {
        return html.replaceAll("(?s)<style.*?</style>", " ")
                .replaceAll("(?s)<script.*?</script>", " ")
                .replaceAll("<[^>]+>", " ")
                .replaceAll("&nbsp;", " ")
                .replaceAll("\\s+", " ");
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }

    private void closeQuietly(Folder folder, Store store) {
        try {
            if (folder != null && folder.isOpen()) {
                folder.close(false);
            }
        } catch (Exception ignored) {
        }
        try {
            if (store != null && store.isConnected()) {
                store.close();
            }
        } catch (Exception ignored) {
        }
    }
}
