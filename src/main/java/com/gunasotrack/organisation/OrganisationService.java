package com.gunasotrack.organisation;

import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentResponse;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentUpdate;
import com.gunasotrack.organisation.api.OrganisationDtos.WardRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.WardResponse;
import com.gunasotrack.organisation.api.OrganisationDtos.WardUpdate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Wards and departments. Nothing is ever deleted, because complaints refer to these rows: an administrator
 * deactivates a ward or department instead, which stops new complaints from using it.
 */
@Service
@Transactional
public class OrganisationService {

    private final WardRepository wards;
    private final DepartmentRepository departments;

    public OrganisationService(WardRepository wards, DepartmentRepository departments) {
        this.wards = wards;
        this.departments = departments;
    }

    // ---------------------------------------------------------------- wards

    @Transactional(readOnly = true)
    public List<WardResponse> listWards() {
        return wards.findAllByOrderByWardNoAsc().stream().map(WardResponse::from).toList();
    }

    public WardResponse createWard(WardRequest request) {
        if (wards.existsByWardNo(request.wardNo())) {
            throw new ConflictException("Ward No. " + request.wardNo() + " already exists.");
        }
        return WardResponse.from(wards.save(new Ward(request.wardNo(), request.name().trim())));
    }

    public WardResponse updateWard(Long id, WardUpdate request) {
        Ward ward = wards.findById(id).orElseThrow(() -> new NotFoundException("Ward not found."));
        ward.rename(request.name().trim());
        ward.setActive(request.active());
        return WardResponse.from(ward);
    }

    // ---------------------------------------------------------------- departments

    @Transactional(readOnly = true)
    public List<DepartmentResponse> listDepartments() {
        return departments.findAllByOrderByNameAsc().stream().map(DepartmentResponse::from).toList();
    }

    public DepartmentResponse createDepartment(DepartmentRequest request) {
        String name = request.name().trim();
        checkNameIsFree(name, null);
        return DepartmentResponse.from(departments.save(new Department(name)));
    }

    public DepartmentResponse updateDepartment(Long id, DepartmentUpdate request) {
        Department department = departments.findById(id)
                .orElseThrow(() -> new NotFoundException("Department not found."));
        String name = request.name().trim();
        checkNameIsFree(name, id);
        department.rename(name);
        department.setActive(request.active());
        return DepartmentResponse.from(department);
    }

    private void checkNameIsFree(String name, Long ownId) {
        departments.findByNameIgnoreCase(name)
                .filter(other -> !other.getId().equals(ownId))
                .ifPresent(other -> {
                    throw new ConflictException("A department called \"" + other.getName() + "\" already exists.");
                });
    }
}
