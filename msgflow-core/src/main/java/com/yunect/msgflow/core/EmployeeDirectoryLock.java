package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.sql.Connection;
import java.sql.SQLException;

/** 在消息或单聊事务内锁定本模块目录记录，使停用与写操作有确定顺序。 */
final class EmployeeDirectoryLock {
    private EmployeeDirectoryLock() { }
    static boolean active(Connection c,ChatIdentity actor,String subject)throws SQLException {
        try(var s=c.prepareStatement("SELECT enabled FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? AND subject_id=? FOR UPDATE")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,subject);
            try(var rows=s.executeQuery()){return rows.next()&&rows.getBoolean(1);}
        }
    }
}
