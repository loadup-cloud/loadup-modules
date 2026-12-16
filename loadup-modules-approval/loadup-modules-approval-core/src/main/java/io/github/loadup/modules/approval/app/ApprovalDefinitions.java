/*
 * Copyright (C) 2025-2026 LoadUp Cloud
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
package io.github.loadup.modules.approval.app;

import static io.github.loadup.modules.approval.app.ApprovalRules.error;
import static io.github.loadup.modules.approval.app.ApprovalRules.human;
import static io.github.loadup.modules.approval.app.ApprovalRules.key;
import static io.github.loadup.modules.approval.app.ApprovalRules.page;
import static io.github.loadup.modules.approval.app.ApprovalRules.permit;
import static io.github.loadup.modules.approval.app.ApprovalRules.require;
import static io.github.loadup.modules.approval.client.Approval.Caller;
import static io.github.loadup.modules.approval.client.Approval.Definition;
import static io.github.loadup.modules.approval.client.Approval.Spec;
import static io.github.loadup.modules.approval.client.Approval.Status;
import static io.github.loadup.modules.approval.client.ApprovalException.Code.APPROVAL_CONFLICT;
import static io.github.loadup.modules.approval.client.ApprovalException.Code.APPROVAL_NOT_FOUND;
import static io.github.loadup.modules.approval.client.ApprovalException.Code.APPROVAL_STALE;

import io.github.loadup.modules.approval.domain.ApprovalRepository;
import java.util.List;
import java.util.function.Consumer;
import org.springframework.transaction.support.TransactionTemplate;

final class ApprovalDefinitions {
    private final ApprovalRepository store;
    private final ApprovalRules rules;
    private final TransactionTemplate tx;

    ApprovalDefinitions(ApprovalRepository store, ApprovalRules rules, TransactionTemplate tx) {
        this.store = store;
        this.rules = rules;
        this.tx = tx;
    }

    List<Definition> list(Caller caller, String app, int offset, int limit) {
        permit(caller, app, "design");
        page(offset, limit);
        return store.definitions(app, offset, limit);
    }

    Definition get(String app, String id) {
        return store.definition(app, id).orElseThrow(() -> error(APPROVAL_NOT_FOUND, "流程版本不存在"));
    }

    Definition active(String app, String flow) {
        return store.active(app, flow).orElseThrow(() -> error(APPROVAL_NOT_FOUND, "流程没有启用版本"));
    }

    Definition create(Caller caller, String app, String flow, Spec spec, String source) {
        permit(caller, app, "design");
        human(caller);
        key(app);
        key(flow);
        return tx.execute(status -> {
            store.lockFlow(app, flow);
            Spec input = spec;
            if (source != null) {
                Definition original = get(app, source);
                require(original.flowKey().equals(flow) && original.status() != Status.DRAFT, "请选择已发布的来源版本");
                input = original.spec();
            }
            rules.validateSpec(app, input, false);
            String id = store.nextId();
            boolean created = store.insertDraft(id, app, flow, input, caller.subject());
            if (!created) {
                throw error(APPROVAL_CONFLICT, "该流程已有待编辑草稿");
            }
            return get(app, id);
        });
    }

    Definition save(Caller caller, String app, String id, long revision, Spec spec) {
        rules.validateSpec(app, spec, false);
        return edit(caller, app, id, revision, Status.DRAFT, current -> store.updateDraft(id, spec, caller.subject()));
    }

    Definition publish(Caller caller, String app, String id, long revision) {
        return edit(caller, app, id, revision, Status.DRAFT, current -> {
            rules.validateSpec(app, current.spec(), true);
            store.publishDefinition(id, app, current.flowKey(), caller.subject());
        });
    }

    Definition retire(Caller caller, String app, String id, long revision) {
        return edit(caller, app, id, revision, Status.ACTIVE, current -> store.retireDefinition(id, caller.subject()));
    }

    private Definition edit(
            Caller caller, String app, String id, long revision, Status expected, Consumer<Definition> operation) {
        permit(caller, app, "design");
        human(caller);
        return tx.execute(status -> {
            store.lockFlow(app, get(app, id).flowKey());
            Definition current = get(app, id);
            if (current.revision() != revision) {
                throw error(APPROVAL_STALE, "流程版本已更新，请刷新");
            }
            if (current.status() != expected) {
                throw error(APPROVAL_CONFLICT, "当前流程状态无法执行此操作");
            }
            operation.accept(current);
            return get(app, id);
        });
    }
}
