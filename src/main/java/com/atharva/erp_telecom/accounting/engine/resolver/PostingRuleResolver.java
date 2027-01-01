package com.atharva.erp_telecom.accounting.engine.resolver;

import com.atharva.erp_telecom.accounting.domain.PostingRule;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.persistence.config.PostingRuleEntity;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingRuleRepository;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * This Service class is used to get the Posting rule corresponding to the combination of the Accounting Event + CompanyId + Posting date
 */


@Slf4j
@Component
@RequiredArgsConstructor
public class PostingRuleResolver {

    private final PostingRuleRepository postingRuleRepository;

    public PostingRuleEntity resolveRule(PostingContext context) {

        log.info(
                "Resolving posting rule for eventType={}, companyCode={}",
                context.getEventType(),
                context.getCompanyCode()
        );

        List<PostingRuleEntity> rules = postingRuleRepository.findActiveRulesWithLines(context.getEventType(),
                context.getCompanyCode(), context.getPostingDate().toLocalDate());
        // A rule of the company itself wins over one for every company.
        List<PostingRuleEntity> own = rules.stream().filter(rule -> rule.getCompanyEntity() != null).toList();
        List<PostingRuleEntity> usable = own.isEmpty() ? rules : own;
        if (usable.size() != 1) {
            throw new IllegalPostingRuleException((usable.isEmpty() ? "No posting rule" : "More than one posting rule")
                    + " found for eventType=" + context.getEventType() + ", companyCode=" + context.getCompanyCode());
        }
        return usable.get(0);
    }
}
