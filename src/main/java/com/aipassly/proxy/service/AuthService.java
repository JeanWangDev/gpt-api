package com.aipassly.proxy.service;

import com.aipassly.proxy.common.BizException;
import com.aipassly.proxy.config.JwtUtil;
import com.aipassly.proxy.dto.LoginReq;
import com.aipassly.proxy.dto.LoginResp;
import com.aipassly.proxy.entity.AdminUser;
import com.aipassly.proxy.entity.MemberUser;
import com.aipassly.proxy.repository.AdminUserRepository;
import com.aipassly.proxy.repository.MemberUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 后台管理员 / 前台会员 两套登录
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final AdminUserRepository adminRepo;
    private final MemberUserRepository memberRepo;
    private final PasswordEncoder encoder;
    private final JwtUtil jwtUtil;
    private final OpLogService opLog;

    public LoginResp adminLogin(LoginReq req) {
        AdminUser admin = adminRepo.findByUsername(req.username())
                .orElseThrow(() -> new BizException(401, "账号或密码错误"));
        if (admin.getStatus() == null || admin.getStatus() != 1) {
            throw new BizException(403, "账号已被禁用");
        }
        if (!encoder.matches(req.password(), admin.getPassword())) {
            throw new BizException(401, "账号或密码错误");
        }
        admin.setLastLoginAt(LocalDateTime.now());
        adminRepo.save(admin);
        String token = jwtUtil.generate(admin.getId(), admin.getUsername(), "ADMIN");
        opLog.log("LOGIN", "admin:" + admin.getUsername(), "后台登录成功");
        return new LoginResp(token, admin.getId(), admin.getUsername(), admin.getNickname(), admin.getRole());
    }

    public LoginResp memberLogin(LoginReq req) {
        MemberUser m = memberRepo.findByEmail(req.username())
                .orElseThrow(() -> new BizException(401, "账号或密码错误"));
        if (!"ACTIVE".equals(m.getStatus())) {
            throw new BizException(403, "账号已被禁用");
        }
        if (!encoder.matches(req.password(), m.getPassword() == null ? "" : m.getPassword())) {
            throw new BizException(401, "账号或密码错误");
        }
        m.setLastLoginAt(LocalDateTime.now());
        memberRepo.save(m);
        String token = jwtUtil.generate(m.getId(), m.getEmail(), "MEMBER");
        return new LoginResp(token, m.getId(), m.getEmail(), m.getNickname(), "MEMBER");
    }

    public void memberRegister(String email, String password, String nickname) {
        if (memberRepo.existsByEmail(email)) {
            throw new BizException("该邮箱已注册");
        }
        MemberUser m = new MemberUser();
        m.setEmail(email);
        m.setPassword(encoder.encode(password));
        m.setNickname(nickname == null || nickname.isBlank() ? email.split("@")[0] : nickname);
        m.setStatus("ACTIVE");
        m.setBalance(BigDecimal.ZERO);
        memberRepo.save(m);
    }

    public AdminUser currentAdmin(String username) {
        return adminRepo.findByUsername(username)
                .orElseThrow(() -> new BizException(401, "登录已失效"));
    }
}
