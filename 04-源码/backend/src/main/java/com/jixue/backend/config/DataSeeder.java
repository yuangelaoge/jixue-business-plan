package com.jixue.backend.config;

import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.UserRepo;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DataSeeder implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    private static final String LOCAL_FIXED_USER_PASSWORD = "ABCDEFG1234567";
    private static final Set<String> LOCAL_FIXED_ACCOUNTS = Set.of("Admin", "Student", "Teacher");
    private static final String DEFAULT_BOOTSTRAP_ADMIN_NAME = "\u7ba1\u7406\u5458";
    private static final String DEFAULT_BOOTSTRAP_ADMIN_ROLE = "ADMIN";
    private static final String DEFAULT_LOCAL_ADMIN_NAME = "\u7ba1\u7406\u5458";
    private static final String DEFAULT_LOCAL_STUDENT_NAME = "\u5b66\u751f";
    private static final String DEFAULT_LOCAL_TEACHER_NAME = "\u8001\u5e08";

    private final UserRepo userRepo;
    private final PasswordEncoder encoder;
    private final Environment environment;
    private final boolean bootstrapAdminEnabled;
    private final String bootstrapAdminAccount;
    private final String bootstrapAdminPassword;
    private final boolean localFixedUsersEnabled;

    public DataSeeder(
            UserRepo userRepo,
            PasswordEncoder encoder,
            Environment environment,
            @Value("${jixue.bootstrap.admin-enabled:false}") boolean bootstrapAdminEnabled,
            @Value("${jixue.bootstrap.admin-account:}") String bootstrapAdminAccount,
            @Value("${jixue.bootstrap.admin-password:}") String bootstrapAdminPassword,
            @Value("${jixue.bootstrap.local-fixed-users-enabled:false}") boolean localFixedUsersEnabled
    ) {
        this.userRepo = userRepo;
        this.encoder = encoder;
        this.environment = environment;
        this.bootstrapAdminEnabled = bootstrapAdminEnabled;
        this.bootstrapAdminAccount = bootstrapAdminAccount;
        this.bootstrapAdminPassword = bootstrapAdminPassword;
        this.localFixedUsersEnabled = localFixedUsersEnabled;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (localFixedUsersEnabled) {
            if (isH2ProfileActive()) {
                ensureLocalFixedUsers();
                return;
            }
            log.warn("local fixed user bootstrap is enabled outside h2 profile; ignoring");
        }

        if (!bootstrapAdminEnabled) {
            return;
        }
        if (hasText(bootstrapAdminAccount) && hasText(bootstrapAdminPassword)) {
            ensureBootstrapAdmin(bootstrapAdminAccount, bootstrapAdminPassword);
        } else {
            log.warn("admin bootstrap is enabled but admin account/password are missing; skipping admin bootstrap");
        }
    }

    private void ensureLocalFixedUsers() {
        List<UserEntity> removableUsers = userRepo.findAll().stream()
                .filter(user -> !LOCAL_FIXED_ACCOUNTS.contains(user.getAccount()))
                .toList();
        if (!removableUsers.isEmpty()) {
            userRepo.deleteAllInBatch(removableUsers);
            log.info("removed {} non-local bootstrap users", removableUsers.size());
        }

        ensureUser("Admin", DEFAULT_LOCAL_ADMIN_NAME, "ADMIN", LOCAL_FIXED_USER_PASSWORD, true);
        ensureUser("Student", DEFAULT_LOCAL_STUDENT_NAME, "STUDENT", LOCAL_FIXED_USER_PASSWORD, true);
        ensureUser("Teacher", DEFAULT_LOCAL_TEACHER_NAME, "TEACHER", LOCAL_FIXED_USER_PASSWORD, true);
    }

    private Long ensureBootstrapAdmin(String account, String password) {
        UserEntity user = userRepo.findByAccount(account).orElseGet(UserEntity::new);
        boolean isNew = user.getId() == null;
        if (isNew) {
            user.setAccount(account);
            user.setPasswordHash(encoder.encode(password));
        }
        if (!hasText(user.getName())) {
            user.setName(DEFAULT_BOOTSTRAP_ADMIN_NAME);
        }
        user.setRole(DEFAULT_BOOTSTRAP_ADMIN_ROLE);
        user.setStatus((short) 0);
        user = userRepo.save(user);
        log.info("ensured bootstrap admin {} (id={})", account, user.getId());
        return user.getId();
    }

    private Long ensureUser(String account, String name, String role, String password, boolean forceUpdate) {
        UserEntity user = userRepo.findByAccount(account).orElseGet(UserEntity::new);
        boolean isNew = user.getId() == null;
        if (isNew) {
            user.setAccount(account);
        }
        if (isNew || forceUpdate) {
            user.setName(name);
            user.setRole(role);
            user.setPasswordHash(encoder.encode(password));
            user.setStatus((short) 0);
            user = userRepo.save(user);
            log.info("ensured user {} (id={})", account, user.getId());
        }
        return user.getId();
    }

    private boolean isH2ProfileActive() {
        return Arrays.stream(environment.getActiveProfiles()).anyMatch("h2"::equalsIgnoreCase);
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
