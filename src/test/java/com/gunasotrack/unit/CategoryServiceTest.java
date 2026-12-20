package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.CategoryService;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.sla.api.SlaDtos.CategoryRequest;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleRequest;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleResponse;
import com.gunasotrack.sla.api.SlaDtos.SlaTerms;
import com.gunasotrack.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T05:00:00Z");

    @Mock
    private CategoryRepository categories;
    @Mock
    private SlaRuleRepository slaRules;
    @Mock
    private DepartmentRepository departments;
    @Mock
    private UserRepository users;

    private CategoryService service;
    private Category water;

    @BeforeEach
    void setUp() {
        service = new CategoryService(categories, slaRules, departments, users, Clock.fixed(NOW, ZoneOffset.UTC));
        Department department = new Department("Water Supply");
        ReflectionTestUtils.setField(department, "id", 1L);
        water = new Category("Water pipe burst", department, Priority.HIGH);
        ReflectionTestUtils.setField(water, "id", 10L);
        lenient().when(categories.findById(10L)).thenReturn(Optional.of(water));
        lenient().when(slaRules.saveAndFlush(any(SlaRule.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static SlaTerms terms(int first, int resolution) {
        return new SlaTerms(Priority.HIGH, first, resolution, true);
    }

    private SlaRule version(int number) {
        return new SlaRule(water, number, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), true, NOW, null, NOW);
    }

    @Test
    void aNewVersionTakesTheNextNumber() {
        when(slaRules.findTopByCategoryIdOrderByVersionDesc(10L)).thenReturn(Optional.of(version(3)));

        SlaRuleResponse added = service.addRuleVersion(new SlaRuleRequest(10L, terms(120, 600)), null);

        assertThat(added.version()).isEqualTo(4);
        assertThat(added.firstResponseMinutes()).isEqualTo(120);
        assertThat(added.resolutionMinutes()).isEqualTo(600);
        assertThat(added.effectiveFrom()).isEqualTo(NOW);
    }

    @Test
    void addingAVersionNeverChangesTheEarlierOne() {
        SlaRule v1 = version(1);
        when(slaRules.findTopByCategoryIdOrderByVersionDesc(10L)).thenReturn(Optional.of(v1));

        service.addRuleVersion(new SlaRuleRequest(10L, terms(30, 60)), null);

        ArgumentCaptor<SlaRule> saved = ArgumentCaptor.forClass(SlaRule.class);
        verify(slaRules).saveAndFlush(saved.capture());
        assertThat(saved.getValue()).isNotSameAs(v1);
        assertThat(v1.getVersion()).isEqualTo(1);
        assertThat(v1.getFirstResponse()).isEqualTo(Duration.ofHours(4));
    }

    @Test
    void theResolutionDeadlineMayNotBeShorterThanTheFirstResponse() {
        when(slaRules.findTopByCategoryIdOrderByVersionDesc(10L)).thenReturn(Optional.of(version(1)));

        assertThatThrownBy(() -> service.addRuleVersion(new SlaRuleRequest(10L, terms(600, 120)), null))
                .isInstanceOf(BusinessException.class);
        verify(slaRules, never()).saveAndFlush(any());
    }

    @Test
    void categoryNamesAreUniqueWhateverTheirCase() {
        when(categories.findByNameIgnoreCase("WATER PIPE BURST")).thenReturn(Optional.of(water));

        assertThatThrownBy(() -> service.createCategory(
                new CategoryRequest(" WATER PIPE BURST ", 1L, Priority.LOW, terms(60, 120)), null))
                .isInstanceOf(ConflictException.class);
        verify(categories, never()).save(any());
    }
}
