package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.resolver.PostingRuleResolver;
import com.atharva.erp_telecom.accounting.persistence.config.PostingRuleEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingRuleRepository;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PostingRuleResolverTest {

    @Mock
    private PostingRuleRepository repository;

    @InjectMocks
    private PostingRuleResolver resolver;

    private final PostingRuleEntity forEveryCompany = new PostingRuleEntity();
    private final PostingRuleEntity ofTheCompany = new PostingRuleEntity();

    PostingRuleResolverTest() {
        ofTheCompany.setCompanyEntity(new CompanyEntity());
    }

    private PostingRuleEntity resolve(PostingRuleEntity... found) {
        PostingContext context = mock(PostingContext.class);
        when(context.getPostingDate()).thenReturn(LocalDateTime.of(2027, 1, 1, 10, 0));
        when(repository.findActiveRulesWithLines(any(), any(), any())).thenReturn(List.of(found));
        return resolver.resolveRule(context);
    }

    @Test
    void theRuleOfTheCompanyWins() {
        assertThat(resolve(forEveryCompany, ofTheCompany)).isSameAs(ofTheCompany);
    }

    @Test
    void otherwiseTheRuleForEveryCompanyIsUsed() {
        assertThat(resolve(forEveryCompany)).isSameAs(forEveryCompany);
    }

    @Test
    void noRuleOrTwoOfTheSameKindIsRefused() {
        assertThatThrownBy(this::resolve).hasMessageStartingWith("No posting rule");
        assertThatThrownBy(() -> resolve(ofTheCompany, ofTheCompany)).hasMessageStartingWith("More than one posting rule");
    }
}
