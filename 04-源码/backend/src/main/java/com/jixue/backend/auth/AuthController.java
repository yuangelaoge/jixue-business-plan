package com.jixue.backend.auth;

import com.jixue.backend.common.BizException;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.UserRepo;
import com.jixue.backend.security.CurrentUser;
import com.jixue.backend.security.JwtService;
import io.jsonwebtoken.Claims;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final UserRepo userRepo;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public AuthController(UserRepo userRepo, PasswordEncoder encoder, JwtService jwt) {
        this.userRepo = userRepo;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    @PostMapping("/login")
    public AuthDto.LoginResp login(@RequestBody AuthDto.LoginReq req) {
        if (req.account() == null || req.password() == null) {
            throw BizException.invalidParam("账号和密码不能为空");
        }
        UserEntity user = userRepo.findByAccount(req.account())
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "账号或密码错误"));
        if (!isUserEnabled(user)) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已被禁用");
        }
        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "账号或密码错误");
        }
        if (req.role() != null && !req.role().equalsIgnoreCase(user.getRole())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "当前账号与所选角色不匹配");
        }
        String accessToken = jwt.issueAccess(user.getId(), user.getRole(), authVersion(user));
        String refreshToken = jwt.issueRefresh(user.getId(), user.getRole(), authVersion(user));
        return new AuthDto.LoginResp(
                accessToken,
                refreshToken,
                new AuthDto.UserDto(
                        String.valueOf(user.getId()),
                        user.getName(),
                        user.getRole(),
                        user.getAvatar(),
                        user.getAccount()
                )
        );
    }

    @PostMapping("/refresh")
    public AuthDto.RefreshResp refresh(@RequestBody AuthDto.RefreshReq req) {
        try {
            Claims claims = jwt.parse(req.refreshToken());
            if (!"refresh".equals(claims.get("typ", String.class))) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "not a refresh token");
            }
            Long uid = claims.get("uid", Number.class).longValue();
            Number tokenVersion = claims.get("ver", Number.class);
            UserEntity user = userRepo.findById(uid)
                    .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "refresh token is invalid"));
            if (!isUserEnabled(user)) {
                throw new BizException(ErrorCode.FORBIDDEN, "account is disabled");
            }
            if (tokenVersion == null || tokenVersion.intValue() != authVersion(user)) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "refresh token has been revoked");
            }
            String role = claims.get("role", String.class);
            if (!user.getRole().equals(role)) {
                throw new BizException(ErrorCode.UNAUTHORIZED, "refresh token role is outdated");
            }
            return new AuthDto.RefreshResp(
                    jwt.issueAccess(uid, user.getRole(), authVersion(user)),
                    jwt.issueRefresh(uid, user.getRole(), authVersion(user))
            );
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "refresh token is invalid");
        }
    }

    @PostMapping("/logout")
    public void logout() {
        Long uid = CurrentUser.id();
        if (uid == null) {
            return;
        }
        userRepo.findById(uid).ifPresent(user -> {
            user.setAuthVersion(authVersion(user) + 1);
            userRepo.save(user);
        });
    }

    @GetMapping("/me")
    public AuthDto.UserDto me() {
        Long uid = CurrentUser.id();
        if (uid == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "not logged in");
        }
        UserEntity user = userRepo.findById(uid)
                .orElseThrow(() -> BizException.notFound("user not found"));
        return new AuthDto.UserDto(
                String.valueOf(user.getId()),
                user.getName(),
                user.getRole(),
                user.getAvatar(),
                user.getAccount()
        );
    }

    private boolean isUserEnabled(UserEntity user) {
        return user.getStatus() == null || user.getStatus() == 0;
    }

    private int authVersion(UserEntity user) {
        return user.getAuthVersion() == null ? 0 : user.getAuthVersion();
    }
}
