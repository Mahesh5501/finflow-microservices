package com.finflow.credit.billing.application;

import com.finflow.credit.billing.domain.BillingStatement;
import com.finflow.credit.billing.dto.StatementResponse;
import com.finflow.credit.billing.persistence.BillingStatementRepository;
import com.finflow.credit.billing.persistence.StatementLineRepository;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.common.CursorKey;
import com.finflow.credit.common.CursorPage;
import com.finflow.credit.security.AuthenticatedUser;
import com.finflow.credit.security.Permissions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class StatementQueryService {

    private final BillingStatementRepository statements;
    private final StatementLineRepository lines;
    private final CardAccountRepository accounts;

    public StatementQueryService(BillingStatementRepository statements, StatementLineRepository lines,
                                 CardAccountRepository accounts) {
        this.statements = statements;
        this.lines = lines;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public CursorPage<StatementResponse> list(Long accountId, AuthenticatedUser user, Integer limit, String cursor) {
        CardAccount account = accounts.findById(accountId).orElseThrow(() -> ApiException.notFound("Card account"));
        Permissions.requireOwnerOrManager(user, account.getCustomerUserId(), Permissions.CARDS_MANAGE, "Card account");
        int size = CursorPage.normalizeLimit(limit);
        CursorKey key = CursorKey.decode(cursor);
        List<BillingStatement> rows = statements.page(accountId, key.createdAt(), key.id(), CursorKey.fetch(size));
        return CursorPage.of(rows, size, StatementResponse::summary, BillingStatement::getCreatedAt,
                BillingStatement::getId);
    }

    @Transactional(readOnly = true)
    public StatementResponse get(Long statementId, AuthenticatedUser user) {
        BillingStatement statement = statements.findById(statementId)
                .orElseThrow(() -> ApiException.notFound("Statement"));
        Permissions.requireOwnerOrManager(user, statement.getCustomerUserId(), Permissions.CARDS_MANAGE, "Statement");
        return StatementResponse.from(statement, lines.findByStatementIdOrderByPostedAtAscIdAsc(statementId));
    }
}
