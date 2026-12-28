/*
 * Copyright (C) 2026 LoadUp Cloud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.loadup.modules.upms;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.domain.PageResult;
import io.github.loadup.commons.enums.CommonResultCodeEnum;
import io.github.loadup.commons.error.CommonException;
import io.github.loadup.components.configcenter.ConfigCenterProvider;
import io.github.loadup.components.configcenter.autoconfigure.ConfigCenterAutoConfiguration;
import io.github.loadup.modules.upms.app.autoconfigure.UpmsAutoConfiguration;
import io.github.loadup.modules.upms.app.security.PasswordPolicySettings;
import io.github.loadup.modules.upms.app.service.AuthenticationService;
import io.github.loadup.modules.upms.app.service.PermissionService;
import io.github.loadup.modules.upms.app.service.RoleService;
import io.github.loadup.modules.upms.app.service.UserService;
import io.github.loadup.modules.upms.app.strategy.LoginCredentials;
import io.github.loadup.modules.upms.app.strategy.LoginStrategyManager;
import io.github.loadup.modules.upms.app.strategy.LoginType;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthProvider;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthToken;
import io.github.loadup.modules.upms.app.strategy.oauth.OAuthUserInfo;
import io.github.loadup.modules.upms.client.command.UserRegisterCommand;
import io.github.loadup.modules.upms.client.dto.PermissionDTO;
import io.github.loadup.modules.upms.client.error.UpmsResultCodeEnum;
import io.github.loadup.modules.upms.client.query.RolePageQuery;
import io.github.loadup.modules.upms.client.query.UserPageQuery;
import io.github.loadup.modules.upms.client.validation.PasswordPolicy.CharacterClass;
import io.github.loadup.modules.upms.domain.gateway.DepartmentGateway;
import io.github.loadup.modules.upms.domain.gateway.LoginLogGateway;
import io.github.loadup.modules.upms.domain.gateway.PermissionGateway;
import io.github.loadup.modules.upms.domain.gateway.RoleGateway;
import io.github.loadup.modules.upms.domain.gateway.UserGateway;
import io.github.loadup.modules.upms.domain.gateway.UserOAuthBindingGateway;
import io.github.loadup.modules.upms.domain.gateway.VerificationCodeStore;
import io.github.loadup.modules.upms.domain.model.Department;
import io.github.loadup.modules.upms.domain.model.Permission;
import io.github.loadup.modules.upms.domain.model.Role;
import io.github.loadup.modules.upms.domain.model.User;
import io.github.loadup.modules.upms.domain.model.UserOAuthBinding;
import io.github.loadup.modules.upms.domain.service.AccessDecisionService;
import io.github.loadup.modules.upms.domain.service.UserPermissionService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class UpmsAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withClassLoader(
                    new FilteredClassLoader("io.github.loadup.modules.upms.infrastructure", "org.springframework.jdbc"))
            .withConfiguration(AutoConfigurations.of(UpmsAutoConfiguration.class))
            .withBean(Clock.class, Clock::systemUTC)
            .withBean(VerificationCodeStore.class, () -> mock(VerificationCodeStore.class))
            .withBean(UserGateway.class, () -> mock(UserGateway.class))
            .withBean(RoleGateway.class, () -> mock(RoleGateway.class))
            .withBean(PermissionGateway.class, () -> mock(PermissionGateway.class))
            .withBean(DepartmentGateway.class, () -> mock(DepartmentGateway.class))
            .withBean(LoginLogGateway.class, () -> mock(LoginLogGateway.class))
            .withBean(UserOAuthBindingGateway.class, () -> mock(UserOAuthBindingGateway.class));

    @Test
    void applicationServicesAssembleWithCustomGatewaysWithoutPersistence() {
        runner.run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(AuthenticationService.class);
            assertThat(context).hasSingleBean(UserService.class).hasSingleBean(LoginStrategyManager.class);
            assertThat(context).hasSingleBean(AccessDecisionService.class).hasSingleBean(UserPermissionService.class);
            assertThat(context).doesNotHaveBean("userGatewayImpl").doesNotHaveBean("upmsPersistenceAutoConfiguration");
        });
    }

    @Test
    void disabledRegistrationRejectsOnlyUnboundOAuthIdentities() {
        var provider = mock(OAuthProvider.class);
        when(provider.getProviderName()).thenReturn("test");
        when(provider.exchangeToken("code", null)).thenReturn(new OAuthToken("token", null, null, null));
        when(provider.getUserInfo("token"))
                .thenReturn(OAuthUserInfo.builder().openId("subject").build());
        runner.withBean(OAuthProvider.class, () -> provider).run(context -> {
            var strategy = context.getBean(LoginStrategyManager.class).getStrategy(LoginType.OAUTH);
            var credentials =
                    LoginCredentials.builder().provider("test").code("code").build();
            var users = context.getBean(UserGateway.class);
            assertThatExceptionOfType(CommonException.class)
                    .isThrownBy(() -> strategy.authenticate(credentials))
                    .satisfies(error ->
                            assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.REGISTRATION_DISABLED));
            Mockito.verifyNoInteractions(
                    users, context.getBean(DepartmentGateway.class), context.getBean(RoleGateway.class));

            var binding = new UserOAuthBinding();
            binding.setUserId("existing");
            when(context.getBean(UserOAuthBindingGateway.class).findByProviderAndOpenId("test", "subject"))
                    .thenReturn(Optional.of(binding));
            var user = new User();
            user.setId("existing");
            user.setStatus((short) 1);
            user.setAccountNonExpired(true);
            user.setAccountNonLocked(true);
            user.setCredentialsNonExpired(true);
            when(users.findById("existing")).thenReturn(Optional.of(user));
            when(users.recordLoginSuccess(Mockito.eq(user), Mockito.isNull(), any()))
                    .thenReturn(true);
            var login = strategy.authenticate(credentials);
            assertThat(login.getUserId()).isEqualTo("existing");
            assertThat(login.isNewUser()).isFalse();
            verify(users, Mockito.never()).save(any());
        });
    }

    @Test
    void publicRegistrationRequiresAnExplicitPolicy() {
        runner.run(context -> assertThatExceptionOfType(CommonException.class)
                .isThrownBy(() -> context.getBean(AuthenticationService.class)
                        .register(new UserRegisterCommand("new_user", "Valid12345", null, null, null)))
                .satisfies(error ->
                        assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.REGISTRATION_DISABLED)));
        runner.withPropertyValues("loadup.modules.upms.registration.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void omittedRoleDoesNotGrantImplicitMembershipAndMissingRoleFailsClosed() {
        var enabled = runner.withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withPropertyValues(
                        "loadup.modules.upms.registration.enabled=true",
                        "loadup.modules.upms.registration.default-department-id=dept");
        var command = new UserRegisterCommand("new_user", "Valid12345", null, null, null);
        enabled.run(context -> {
            var dept = new Department();
            dept.setStatus((short) 1);
            when(context.getBean(DepartmentGateway.class).findById("dept")).thenReturn(Optional.of(dept));
            when(context.getBean(UserGateway.class).save(any())).thenAnswer(call -> {
                User user = call.getArgument(0);
                user.setId("new");
                return user;
            });
            var result = context.getBean(AuthenticationService.class).register(command);
            assertThat(result.getDeptId()).isEqualTo("dept");
            assertThat(result.getRoles()).isEmpty();
            var roles = context.getBean(RoleGateway.class);
            verify(roles).findByUserId("new");
            Mockito.verifyNoMoreInteractions(roles);
        });
        enabled.withPropertyValues("loadup.modules.upms.registration.default-role-code=MISSING")
                .run(context -> {
                    assertThatExceptionOfType(CommonException.class)
                            .isThrownBy(() ->
                                    context.getBean(AuthenticationService.class).register(command))
                            .satisfies(error ->
                                    assertThat(error.getResultCode()).isEqualTo(UpmsResultCodeEnum.ROLE_NOT_FOUND));
                    Mockito.verifyNoInteractions(context.getBean(UserGateway.class));
                });
    }

    @Test
    void rejectsMalformedRegistrationBeforeCallingGateways() {
        runner.withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withPropertyValues(
                        "loadup.modules.upms.registration.enabled=true",
                        "loadup.modules.upms.registration.default-department-id=dept")
                .run(context -> {
                    var service = context.getBean(AuthenticationService.class);
                    for (var command : List.of(
                            new UserRegisterCommand("ab", "Valid12345", null, null, null),
                            new UserRegisterCommand("a b", "Valid12345", null, null, null),
                            new UserRegisterCommand("new_user", "Valid12345", "x".repeat(51), null, null),
                            new UserRegisterCommand("new_user", "Valid12345", null, "invalid", null),
                            new UserRegisterCommand("new_user", "Valid12345", null, null, "123"))) {
                        assertThatExceptionOfType(CommonException.class)
                                .isThrownBy(() -> service.register(command))
                                .satisfies(error -> assertThat(error.getResultCode())
                                        .isEqualTo(CommonResultCodeEnum.PARAM_ILLEGAL));
                    }
                    Mockito.verifyNoInteractions(
                            context.getBean(UserGateway.class), context.getBean(RoleGateway.class));
                });
    }

    @Test
    void preservesDelegatingAndLegacyBcryptPasswordMatching() {
        runner.run(context -> {
            var encoder = context.getBean(PasswordEncoder.class);
            var encoded = encoder.encode("synthetic-password");
            assertThat(encoded).startsWith("{bcrypt}");
            assertThat(encoder.matches("synthetic-password", encoded)).isTrue();
            assertThat(encoder.matches("synthetic-password", new BCryptPasswordEncoder().encode("synthetic-password")))
                    .isTrue();
            assertThat(encoder.matches("wrong", encoded)).isFalse();
        });
    }

    @Test
    void updatesPasswordStrengthFromConfigCenterAndRestoresTheLocalDefaultOnDeletion() {
        var provider = mock(ConfigCenterProvider.class);
        var unsubscribe = mock(Runnable.class);
        var listener = new AtomicReference<Consumer<String>>();
        when(provider.getConfig(PasswordPolicySettings.CONFIG_KEY)).thenReturn("strong");
        when(provider.subscribe(eq(PasswordPolicySettings.CONFIG_KEY), any())).thenAnswer(call -> {
            listener.set(call.getArgument(1));
            return unsubscribe;
        });

        runner.withConfiguration(AutoConfigurations.of(ConfigCenterAutoConfiguration.class))
                .withBean(ConfigCenterProvider.class, () -> provider)
                .run(context -> {
                    var policy = context.getBean(PasswordPolicySettings.class);
                    var strong = policy.currentPolicy().requirements();
                    assertThat(strong.minCharacters()).isEqualTo(12);
                    assertThat(strong.requiredCharacterClasses())
                            .containsExactly(
                                    CharacterClass.UPPERCASE,
                                    CharacterClass.LOWERCASE,
                                    CharacterClass.DIGIT,
                                    CharacterClass.SYMBOL);
                    assertThatExceptionOfType(CommonException.class)
                            .isThrownBy(() -> policy.currentPolicy().requireValid("normal-only"));
                    policy.currentPolicy().requireValid("ExamplePass1!");
                    listener.get().accept("unsupported");
                    assertThatExceptionOfType(CommonException.class)
                            .isThrownBy(() -> policy.currentPolicy().requireValid("normal-only"));
                    listener.get().accept(null);
                    var normal = policy.currentPolicy().requirements();
                    assertThat(normal.minCharacters()).isEqualTo(8);
                    assertThat(normal.requiredCharacterClasses()).isEmpty();
                    policy.currentPolicy().requireValid("normal-only");
                    listener.get().accept("strong");
                    assertThatExceptionOfType(CommonException.class)
                            .isThrownBy(() -> policy.currentPolicy().requireValid("normal-only"));
                });
        verify(unsubscribe).run();
    }

    @Test
    void showsOnlyGrantedPagesInTheirVisibleMenuGroups() {
        runner.run(context -> {
            var role = new Role();
            role.setId("operator");
            role.setStatus((short) 1);
            var group = menu("operations", null, null, 10);
            var files = menu("files", group.getId(), "/files", 10);
            var transfer = menu("transfer", group.getId(), "/transfer", 20);
            var approval = menu("approval", group.getId(), "/approval", 30);
            var hidden = menu("hidden", group.getId(), "/forms/design", 40);
            hidden.setVisible(false);
            var roles = context.getBean(RoleGateway.class);
            var permissions = context.getBean(PermissionGateway.class);
            when(roles.findByUserId("operator-user")).thenReturn(List.of(role));
            when(roles.findPermissionIdsByRoleIds(List.of(role.getId())))
                    .thenReturn(Map.of(role.getId(), List.of(transfer.getId(), hidden.getId(), files.getId())));
            when(permissions.findByPermissionType((short) 1))
                    .thenReturn(List.of(approval, transfer, hidden, files, group));

            var service = context.getBean(PermissionService.class);
            assertThat(service.getUserMenuTree("operator-user")).singleElement().satisfies(root -> {
                assertThat(root.getId()).isEqualTo(group.getId());
                assertThat(root.getChildren()).extracting(PermissionDTO::getId).containsExactly("files", "transfer");
            });
            assertThat(service.getUserMenuTree("unassigned-user")).isEmpty();
            group.setResourcePath("/private");
            assertThat(service.getUserMenuTree("operator-user")).isEmpty();
            group.setResourcePath(null);
            group.setStatus((short) 0);
            assertThat(service.getUserMenuTree("operator-user")).isEmpty();
        });
    }

    @Test
    void completePermissionTreeRejectsUnreachableBranchesAndOrdersSiblings() {
        runner.run(context -> {
            var gateway = context.getBean(PermissionGateway.class);
            var service = context.getBean(PermissionService.class);
            var root = menu("root", "0", null, 1);
            var a = menu("a", "root", null, 1);
            var b = menu("b", "root", null, 1);
            var first = menu("first", null, null, 0);
            when(gateway.findAll()).thenReturn(List.of(b, root, a, first));
            var tree = service.getPermissionTree();
            assertThat(tree).extracting(PermissionDTO::getId).containsExactly("first", "root");
            assertThat(tree.getLast().getChildren())
                    .extracting(PermissionDTO::getId)
                    .containsExactly("a", "b");
            a.setParentId("missing");
            assertThatThrownBy(service::getPermissionTree)
                    .isInstanceOfSatisfying(
                            CommonException.class,
                            e -> assertThat(e.getResultCode())
                                    .isEqualTo(UpmsResultCodeEnum.PARENT_PERMISSION_DOES_NOT_EXIST));
            a.setParentId("b");
            b.setParentId("a");
            assertThatThrownBy(service::getPermissionTree)
                    .isInstanceOfSatisfying(
                            CommonException.class,
                            e -> assertThat(e.getResultCode())
                                    .isEqualTo(UpmsResultCodeEnum.PERMISSION_HIERARCHY_CONTAINS_A_CYCLE));
        });
    }

    @Test
    void buildsDeepPermissionChainWithoutRecursiveTraversal() {
        runner.run(context -> {
            var nodes = new ArrayList<Permission>();
            for (int i = 1; i <= 10000; i++) {
                nodes.add(menu("p" + i, i == 1 ? null : "p" + (i - 1), null, i));
            }
            when(context.getBean(PermissionGateway.class).findAll()).thenReturn(nodes);
            var item =
                    context.getBean(PermissionService.class).getPermissionTree().getFirst();
            for (int i = 1; i < nodes.size(); i++) {
                item = item.getChildren().getFirst();
            }
            assertThat(item.getId()).isEqualTo("p10000");
        });
    }

    @Test
    void roleTreeBatchesRelationsAndDeduplicatesSharedPermissionsAcrossBatches() {
        runner.run(context -> {
            var roles = context.getBean(RoleGateway.class);
            var permissions = context.getBean(PermissionGateway.class);
            var rows = IntStream.range(0, 257)
                    .mapToObj(i -> {
                        var role = new Role();
                        role.setId("r" + i);
                        role.setRoleName("Role " + i);
                        if (i > 0) {
                            role.setParentId("r0");
                        }
                        return role;
                    })
                    .toList();
            when(roles.findAll()).thenReturn(rows);
            when(roles.findPermissionIdsByRoleIds(anyList()))
                    .thenAnswer(call -> call.<List<String>>getArgument(0).stream()
                            .collect(Collectors.toMap(id -> id, id -> List.of("shared"))));
            when(permissions.findSummariesByIds(List.of("shared"))).thenReturn(List.of(menu("shared", null, null, 1)));
            var tree = context.getBean(RoleService.class).getRoleTree();
            assertThat(tree).hasSize(1);
            assertThat(tree.getFirst().getChildren()).hasSize(256).allSatisfy(child -> {
                assertThat(child.getParentRoleName()).isEqualTo("Role 0");
                assertThat(child.getPermissions())
                        .extracting(PermissionDTO::getId)
                        .containsExactly("shared");
                assertThat(child.getDepartmentIds()).isEmpty();
            });
            verify(roles, times(2)).findPermissionIdsByRoleIds(anyList());
            verify(roles, times(2)).findDepartmentIdsByRoleIds(anyList());
            verify(permissions).findSummariesByIds(List.of("shared"));
            verify(roles, never()).findNamesByIds(anyList());
            verify(roles, never()).findById(any());
            verify(roles, never()).findDepartmentIdsByRoleId(any());
            verify(permissions, never()).findByRoleId(any());
        });
    }

    @Test
    void userPageBatchesSharedRolesAndDepartmentsAndSkipsEmptyPages() {
        runner.run(context -> {
            var users = context.getBean(UserGateway.class);
            var roles = context.getBean(RoleGateway.class);
            var departments = context.getBean(DepartmentGateway.class);
            var service = context.getBean(UserService.class);
            var query = UserPageQuery.builder();
            var records = List.of("b", "a", "c").stream()
                    .map(id -> {
                        var user = new User();
                        user.setId(id);
                        user.setDeptId("d");
                        return user;
                    })
                    .toList();
            when(users.search(any(), any()))
                    .thenReturn(PageResult.of(records, 3L, 1, 20))
                    .thenReturn(PageResult.of(List.of(), 3L, 2, 20));
            var ids = IntStream.range(0, 257).mapToObj(i -> "role" + i).toList();
            when(roles.findRoleIdsByUserIds(List.of("b", "a", "c")))
                    .thenReturn(Map.of("a", List.of("role0"), "b", ids));
            when(roles.findByIds(anyList())).thenAnswer(call -> {
                List<String> batch = call.getArgument(0);
                return batch.reversed().stream()
                        .map(id -> {
                            var role = new Role();
                            role.setId(id);
                            role.setStatus((short) 0);
                            return role;
                        })
                        .toList();
            });
            when(departments.findNamesByIds(List.of("d"))).thenReturn(Map.of("d", "Operations"));
            var page = List.copyOf(service.queryUsers(query.build()).getData());
            assertThat(page).extracting(user -> user.getId()).containsExactly("b", "a", "c");
            assertThat(page).allSatisfy(user -> assertThat(user.getDeptName()).isEqualTo("Operations"));
            assertThat(page.get(0).getRoles()).extracting(role -> role.getId()).containsExactlyElementsOf(ids);
            assertThat(page.get(1).getRoles()).singleElement().satisfies(role -> {
                assertThat(role.getId()).isEqualTo("role0");
                assertThat(role.getStatus()).isEqualTo((short) 0);
            });
            assertThat(page.get(2).getRoles()).isEmpty();
            query.page(2);
            var empty = service.queryUsers(query.build());
            assertThat(empty.getData()).isEmpty();
            assertThat(empty.getPageInfo().totalCount()).isEqualTo(3L);
            verify(roles).findRoleIdsByUserIds(List.of("b", "a", "c"));
            verify(roles).findByIds(ids.subList(0, 256));
            verify(roles).findByIds(ids.subList(256, 257));
            verify(departments).findNamesByIds(List.of("d"));
            Mockito.verifyNoMoreInteractions(roles, departments);
        });
    }

    @Test
    void rolePageUsesOnlyPageIdsAndSkipsAssemblyOnEmptyPage() {
        runner.run(context -> {
            var roles = context.getBean(RoleGateway.class);
            var permissions = context.getBean(PermissionGateway.class);
            var service = context.getBean(RoleService.class);
            var query = RolePageQuery.builder().size(1).page(2).build();
            var role = new Role();
            role.setId("child");
            role.setRoleName("Child");
            role.setParentId("parent");
            when(roles.search(any(), any()))
                    .thenReturn(PageResult.of(List.of(role), 2L, 2, 1))
                    .thenReturn(PageResult.of(List.of(), 2L, 3, 1));
            when(roles.findNamesByIds(List.of("parent"))).thenReturn(Map.of("parent", "Parent"));
            when(roles.findDepartmentIdsByRoleIds(List.of("child"))).thenReturn(Map.of("child", List.of("dept")));
            assertThat(service.queryRoles(query).getData()).singleElement().satisfies(item -> {
                assertThat(item.getParentRoleName()).isEqualTo("Parent");
                assertThat(item.getDepartmentIds()).containsExactly("dept");
                assertThat(item.getPermissions()).isEmpty();
            });
            var empty =
                    service.queryRoles(RolePageQuery.builder().size(1).page(3).build());
            assertThat(empty.getData()).isEmpty();
            assertThat(empty.getPageInfo().totalCount()).isEqualTo(2L);
            verify(roles, never()).findAll();
            verify(roles).findNamesByIds(List.of("parent"));
            verify(roles).findPermissionIdsByRoleIds(List.of("child"));
            verify(roles).findDepartmentIdsByRoleIds(List.of("child"));
            verify(permissions, never()).findSummariesByIds(anyList());
            verify(permissions, never()).findByRoleId(any());
        });
    }

    @Test
    void largeGrantSetIsSplitEvenWhenOnlyOneRoleIsReturned() {
        runner.run(context -> {
            var roles = context.getBean(RoleGateway.class);
            var permissions = context.getBean(PermissionGateway.class);
            var role = new Role();
            role.setId("role");
            role.setRoleName("Role");
            var ids = IntStream.range(0, 513).mapToObj(i -> "p" + i).toList();
            when(roles.findAll()).thenReturn(List.of(role));
            when(roles.findPermissionIdsByRoleIds(List.of("role"))).thenReturn(Map.of("role", ids));
            when(permissions.findSummariesByIds(anyList())).thenAnswer(call -> {
                var batch = call.<List<String>>getArgument(0);
                assertThat(batch.size()).isBetween(1, 256);
                return batch.stream().map(id -> menu(id, null, null, 0)).toList();
            });
            var tree = context.getBean(RoleService.class).getRoleTree();
            assertThat(tree.getFirst().getPermissions())
                    .extracting(PermissionDTO::getId)
                    .containsExactlyElementsOf(ids);
            verify(permissions, times(3)).findSummariesByIds(anyList());
        });
    }

    private static Permission menu(String id, String parentId, String path, int order) {
        var permission = new Permission();
        permission.setId(id);
        permission.setParentId(parentId);
        permission.setResourcePath(path);
        permission.setPermissionCode("admin:menu:" + id);
        permission.setPermissionType((short) 1);
        permission.setSortOrder(order);
        permission.setStatus((short) 1);
        permission.setVisible(true);
        return permission;
    }

    @Test
    void preservesDomainServiceReplacementConditions() {
        var permissions = mock(UserPermissionService.class);
        var decisions = mock(AccessDecisionService.class);
        runner.withBean(UserPermissionService.class, () -> permissions)
                .withBean(AccessDecisionService.class, () -> decisions)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(UserPermissionService.class);
                    assertThat(context).hasSingleBean(AccessDecisionService.class);
                    assertThat(context.getBean(UserPermissionService.class)).isSameAs(permissions);
                    assertThat(context.getBean(AccessDecisionService.class)).isSameAs(decisions);
                });
    }
}
