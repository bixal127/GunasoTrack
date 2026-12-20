package com.gunasotrack.sla;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.sla.api.SlaDtos.CategoryRequest;
import com.gunasotrack.sla.api.SlaDtos.CategoryResponse;
import com.gunasotrack.sla.api.SlaDtos.CategoryUpdate;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleRequest;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleResponse;
import com.gunasotrack.sla.api.SlaDtos.SlaTerms;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Complaint categories and their versioned SLA rules.
 *
 * <p>SLA rules are never edited or deleted. Changing a category's deadlines inserts the next version; complaints
 * keep the version that was in force when they were filed, so a change never moves an existing complaint's
 * deadlines. Two administrators adding a version at the same moment would both pick the same number: the unique
 * constraint (category_id, version) rejects the second, which the API reports as 409 Conflict.
 */
@Service
@Transactional
public class CategoryService {

    private final CategoryRepository categories;
    private final SlaRuleRepository slaRules;
    private final DepartmentRepository departments;
    private final UserRepository users;
    private final Clock clock;

    public CategoryService(CategoryRepository categories, SlaRuleRepository slaRules, DepartmentRepository departments,
                           UserRepository users, Clock clock) {
        this.categories = categories;
        this.slaRules = slaRules;
        this.departments = departments;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories() {
        Map<Long, SlaRule> current = slaRules.findCurrentVersions().stream()
                .collect(Collectors.toMap(r -> r.getCategory().getId(), Function.identity()));
        return categories.findAllWithDepartment().stream()
                .map(c -> CategoryResponse.from(c, current.get(c.getId())))
                .toList();
    }

    public CategoryResponse createCategory(CategoryRequest request, Long adminId) {
        String name = request.name().trim();
        checkNameIsFree(name, null);
        Department department = activeDepartment(request.departmentId());
        Category category = categories.save(new Category(name, department, request.defaultPriority()));
        SlaRule first = slaRules.save(newRule(category, 1, request.sla(), adminId));
        return CategoryResponse.from(category, first);
    }

    public CategoryResponse updateCategory(Long id, CategoryUpdate request) {
        Category category = category(id);
        String name = request.name().trim();
        checkNameIsFree(name, id);
        Department department = category.getDepartment().getId().equals(request.departmentId())
                ? category.getDepartment()            // keep it even if deactivated meanwhile
                : activeDepartment(request.departmentId());
        category.update(name, department, request.defaultPriority(), request.active());
        return CategoryResponse.from(category, slaRules.findTopByCategoryIdOrderByVersionDesc(id).orElse(null));
    }

    @Transactional(readOnly = true)
    public List<SlaRuleResponse> ruleVersions(Long categoryId) {
        category(categoryId);
        return slaRules.findVersions(categoryId).stream().map(SlaRuleResponse::from).toList();
    }

    /** Adds the next version of a category's SLA rule. Earlier versions stay exactly as they were. */
    public SlaRuleResponse addRuleVersion(SlaRuleRequest request, Long adminId) {
        Category category = category(request.categoryId());
        int next = slaRules.findTopByCategoryIdOrderByVersionDesc(category.getId())
                .map(r -> r.getVersion() + 1)
                .orElse(1);
        return SlaRuleResponse.from(slaRules.saveAndFlush(newRule(category, next, request.sla(), adminId)));
    }

    private SlaRule newRule(Category category, int version, SlaTerms terms, Long adminId) {
        if (terms.resolutionMinutes() < terms.firstResponseMinutes()) {
            throw new BusinessException("The resolution deadline can't be shorter than the first-response deadline.");
        }
        User admin = adminId == null ? null : users.getReferenceById(adminId);
        Instant now = clock.instant();
        return new SlaRule(category, version, terms.priority(), Duration.ofMinutes(terms.firstResponseMinutes()),
                Duration.ofMinutes(terms.resolutionMinutes()), terms.useBusinessHours(), now, admin, now);
    }

    private Category category(Long id) {
        return categories.findById(id).orElseThrow(() -> new NotFoundException("Category not found."));
    }

    private Department activeDepartment(Long id) {
        Department department = departments.findById(id)
                .orElseThrow(() -> new NotFoundException("Department not found."));
        if (!department.isActive()) {
            throw new BusinessException("The department " + department.getName() + " is deactivated.");
        }
        return department;
    }

    private void checkNameIsFree(String name, Long ownId) {
        categories.findByNameIgnoreCase(name)
                .filter(other -> !other.getId().equals(ownId))
                .ifPresent(other -> {
                    throw new ConflictException("A category called \"" + other.getName() + "\" already exists.");
                });
    }
}
