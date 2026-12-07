package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 环信模块自有映射；开户确认只能由本模块可信的供应商适配流程调用。 */
final class JdbcEasemobAccountMapping implements EasemobAccountMapping {
    private final DataSource dataSource;
    private final EmployeeDirectory directory;
    private final String appScope;
    JdbcEasemobAccountMapping(DataSource dataSource, EmployeeDirectory directory, URI origin, String org, String app) {
        this.dataSource=Objects.requireNonNull(dataSource);this.directory=Objects.requireNonNull(directory);
        this.appScope=new EasemobEndpoint(origin,org,app).uri("token").toString();
    }
    boolean forEndpoint(EasemobEndpoint endpoint){return appScope.equals(endpoint.uri("token").toString());}
    @Override public Optional<String> find(ChatIdentity identity) {
        Objects.requireNonNull(identity);
        if(!directory.active(identity))return Optional.empty();
        var row=read(key(identity));
        return row.filter(Account::registered).filter(ignored->directory.active(identity)).map(Account::username);
    }
    String reserve(ChatIdentity identity) {
        Objects.requireNonNull(identity);requireActive(identity);String key=key(identity);
        var existing=read(key);if(existing.isPresent()){requireActive(identity);return existing.get().username();}
        var username="m"+UUID.randomUUID().toString().replace("-","");
        try(var c=dataSource.getConnection();var statement=c.prepareStatement("INSERT INTO msgflow_easemob_account (identity_key, username, registered) VALUES (?, ?, ?)")) {
            statement.setString(1,key);statement.setString(2,username);statement.setBoolean(3,false);statement.executeUpdate();
        }catch(SQLException failure){
            if(failure.getSQLState()==null||!failure.getSQLState().startsWith("23"))throw new IllegalStateException("IM account storage unavailable");
            username=read(key).orElseThrow(()->new IllegalStateException("IM account allocation conflict")).username();
        }
        requireActive(identity);return username;
    }
    void confirmRegistered(ChatIdentity identity,String username) {
        Objects.requireNonNull(identity);requireActive(identity);
        if(!EasemobEndpoint.user(username))throw new IllegalArgumentException("Invalid IM account");
        int count;
        try(var c=dataSource.getConnection();var statement=c.prepareStatement("UPDATE msgflow_easemob_account SET registered = ? WHERE identity_key = ? AND username = ?")) {
            statement.setBoolean(1,true);statement.setString(2,key(identity));statement.setString(3,username);
            count=statement.executeUpdate();
        }catch(SQLException failure){throw new IllegalStateException("IM account storage unavailable");}
        if(count!=1 && !(count==0 && read(key(identity)).filter(a->a.registered()&&a.username().equals(username)).isPresent()))
            throw new IllegalArgumentException("IM account mapping mismatch");
    }
    private Optional<Account> read(String key) {
        try(var c=dataSource.getConnection();var statement=c.prepareStatement("SELECT username, registered FROM msgflow_easemob_account WHERE identity_key = ?")) {
            statement.setString(1,key);try(var rows=statement.executeQuery()) {
                if(!rows.next())return Optional.empty();String username=rows.getString(1);boolean registered=rows.getBoolean(2);
                if(!EasemobEndpoint.user(username)||rows.wasNull()||rows.next())throw new IllegalStateException("Invalid IM account mapping");
                return Optional.of(new Account(username,registered));
            }
        }catch(SQLException failure){throw new IllegalStateException("IM account storage unavailable");}
    }
    private void requireActive(ChatIdentity identity){if(!directory.active(identity))throw new IllegalStateException("Employee unavailable");}
    private String key(ChatIdentity identity) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            for(var value:java.util.List.of(appScope,identity.issuer(),identity.tenantId(),identity.subjectId())){
                var bytes=value.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException("SHA-256 unavailable");}
    }
    private record Account(String username,boolean registered) { }
}
