package com.zhixunyun.ai;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** 通过固定白名单限定可调用的只读业务工具。 */
public enum AiTool {
    list_work_orders(Set.of("ADMIN", "MAINTAINER")),
    get_work_order_detail(Set.of("ADMIN", "MAINTAINER")),
    list_work_order_operations(Set.of("ADMIN", "MAINTAINER")),
    list_fault_records(Set.of("ADMIN", "INSPECTOR", "MAINTAINER")),
    get_fault_record_detail(Set.of("ADMIN", "INSPECTOR", "MAINTAINER")),
    list_inspection_tasks(Set.of("ADMIN", "INSPECTOR")),
    get_inspection_task_detail(Set.of("ADMIN", "INSPECTOR")),
    get_dashboard_overview(Set.of("ADMIN", "INSPECTOR", "MAINTAINER"));

    private final Set<String> roles;
    AiTool(Set<String> roles) { this.roles = roles; }
    public boolean allows(String role) { return roles.contains(role); }
    public static AiTool parse(String name) {
        try { return valueOf(name); }
        catch (IllegalArgumentException | NullPointerException ex) { throw AiGatewayException.invalid(); }
    }
    public static List<String> forRole(String role) {
        return Arrays.stream(values()).filter(t -> t.allows(role)).map(Enum::name).toList();
    }
}
