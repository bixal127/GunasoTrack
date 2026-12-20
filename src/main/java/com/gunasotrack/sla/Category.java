package com.gunasotrack.sla;

import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.organisation.Department;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A type of problem a citizen can report. The category decides the department and the SLA rule. */
@Entity
@Table(name = "categories")
public class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id")
    private Department department;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Priority defaultPriority;

    @Column(nullable = false)
    private boolean active = true;

    protected Category() {
    }

    public Category(String name, Department department, Priority defaultPriority) {
        this.name = name;
        this.department = department;
        this.defaultPriority = defaultPriority;
    }

    public void update(String name, Department department, Priority defaultPriority, boolean active) {
        this.name = name;
        this.department = department;
        this.defaultPriority = defaultPriority;
        this.active = active;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public Department getDepartment() { return department; }
    public Priority getDefaultPriority() { return defaultPriority; }
    public boolean isActive() { return active; }
}
