package com.yunect.msgflow.core.api;

/** msgFlow 自有员工目录；员工主体由 Identity 登录令牌确定。 */
public interface EmployeeDirectory extends ContactDirectory,ContactEligibility {
    Employee save(ChatIdentity administrator,Employee employee);
    EmployeePage list(ChatIdentity administrator,String keyword,String after);
    java.util.Optional<Employee> find(ChatIdentity administrator,String subjectId);
    boolean active(ChatIdentity actor);
    record Employee(String subjectId,String displayName,String organization,boolean enabled,long version) { }
    record EmployeePage(java.util.List<Employee> items,String nextCursor) { }
}
