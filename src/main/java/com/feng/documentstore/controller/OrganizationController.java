package com.feng.documentstore.controller;

import com.baomidou.mybatisplus.extension.api.R;
import com.feng.documentstore.model.domain.Organization;
import com.feng.documentstore.model.request.AddMemberRequest;
import com.feng.documentstore.model.request.AssignRoleRequest;
import com.feng.documentstore.model.request.CreateDeptRequest;
import com.feng.documentstore.model.request.CreateOrgRequest;
import com.feng.documentstore.service.OrganizationService;
import com.feng.documentstore.utils.RequestAuth;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * Organization / department / member / role HTTP APIs.
 */
@RestController
@RequestMapping("/org")
@RequiredArgsConstructor
public class OrganizationController {

    private final OrganizationService organizationService;

    @PostMapping
    public R<Long> createOrganization(@RequestBody CreateOrgRequest body, HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        String name = body == null ? null : body.getName();
        Long orgId = organizationService.createOrganization(name, operatorId);
        return R.ok(orgId);
    }

    @GetMapping("/mine")
    public R<List<Organization>> listMyOrganizations(HttpServletRequest request) {
        Long userId = RequestAuth.userId(request);
        return R.ok(organizationService.listMyOrganizations(userId));
    }

    @PostMapping("/{orgId}/members")
    public R<Void> addMember(@PathVariable Long orgId,
                             @RequestBody AddMemberRequest body,
                             HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        Long userId = body == null ? null : body.getUserId();
        organizationService.addMember(orgId, userId, operatorId);
        return R.ok(null);
    }

    @DeleteMapping("/{orgId}/members/{userId}")
    public R<Void> removeMember(@PathVariable Long orgId,
                                @PathVariable Long userId,
                                HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        organizationService.removeMember(orgId, userId, operatorId);
        return R.ok(null);
    }

    @PostMapping("/{orgId}/departments")
    public R<Long> createDepartment(@PathVariable Long orgId,
                                    @RequestBody CreateDeptRequest body,
                                    HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        String name = body == null ? null : body.getName();
        Long parentId = body == null ? null : body.getParentId();
        Long deptId = organizationService.createDepartment(orgId, name, parentId, operatorId);
        return R.ok(deptId);
    }

    @PostMapping("/{orgId}/departments/{deptId}/members")
    public R<Void> addDepartmentMember(@PathVariable Long orgId,
                                       @PathVariable Long deptId,
                                       @RequestBody AddMemberRequest body,
                                       HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        Long userId = body == null ? null : body.getUserId();
        organizationService.addDepartmentMember(orgId, deptId, userId, operatorId);
        return R.ok(null);
    }

    @PostMapping("/{orgId}/roles")
    public R<Void> assignRole(@PathVariable Long orgId,
                              @RequestBody AssignRoleRequest body,
                              HttpServletRequest request) {
        Long operatorId = RequestAuth.userId(request);
        Long userId = body == null ? null : body.getUserId();
        String roleCode = body == null ? null : body.getRoleCode();
        String scopeType = body == null ? null : body.getScopeType();
        Long scopeId = body == null ? null : body.getScopeId();
        organizationService.assignRole(orgId, userId, roleCode, scopeType, scopeId, operatorId);
        return R.ok(null);
    }
}
