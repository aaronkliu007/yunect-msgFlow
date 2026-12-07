package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.JdbcIdentityBootstrap;
import com.yunect.msgflow.identity.api.AccountManagement;
import java.io.Console;
import java.net.URI;
import java.util.Arrays;
import org.yunect.foundation.jdbc.NamedDataSourceFactory;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;

/** 独立离线命令，不注册网络接口，不创建表或数据库账号。 */
public final class AccountBootstrapCommand {
    interface Input {
        String readLine(String prompt);
        char[] readPassword(String prompt);
        void print(String value);
    }
    interface Bootstrap {
        void create(String url, String user, char[] databasePassword, AccountManagement.Actor actor, String login, char[] password);
    }
    private AccountBootstrapCommand() { }

    public static void main(String[] args) {
        if (args.length == 1 && "--plan".equals(args[0])) {
            System.out.println("离线首次管理员引导：使用已迁移的空身份库；确认目标后写入账号、管理员角色、审计及引导封印，不创建表或数据库用户。");
            return;
        }
        Console console = System.console();
        if (args.length != 0 || console == null) {
            System.err.println("需要交互式控制台；不接受命令行密码或重定向输入。");
            System.exit(2);
            return;
        }
        Input input = new Input() {
            public String readLine(String prompt) { return console.readLine("%s", prompt); }
            public char[] readPassword(String prompt) { return console.readPassword("%s", prompt); }
            public void print(String value) { console.printf("%s%n", value); }
        };
        int result = run(input, (url, user, dbPassword, actor, login, password) -> {
            try (var dataSource = NamedDataSourceFactory.create(url, user, new String(dbPassword), 1)) {
                new JdbcIdentityBootstrap(dataSource, new Pbkdf2PasswordHasher()).create(actor, login, password);
            }
        });
        if (result != 0) System.exit(result);
    }

    static int run(Input input, Bootstrap bootstrap) {
        char[] dbPassword = null, password = null, confirmation = null;
        try {
            String url = text(input.readLine("账号库 MySQL JDBC 地址（不含参数）: "));
            validateUrl(url);
            String user = text(input.readLine("账号库专用数据库账号: "));
            var actor = new AccountManagement.Actor("https://msgflow.local",
                    text(input.readLine("租户标识: ")), text(input.readLine("管理员主体标识: ")));
            String login = text(input.readLine("管理员登录名: "));
            dbPassword = input.readPassword("数据库密码: ");
            password = input.readPassword("管理员初始密码: ");
            confirmation = input.readPassword("再次输入管理员初始密码: ");
            if (dbPassword == null || dbPassword.length == 0 || password == null || confirmation == null || !Arrays.equals(password, confirmation))
                throw new IllegalArgumentException();
            input.print("将向 " + url + " 以账号 " + user + " 写入首次管理员；签发方 " + actor.issuer()
                    + "，租户 " + actor.tenantId() + "，主体 " + actor.subjectId() + "，登录名 " + login + "。请先确认目标库及 SQL 预览。");
            if (!"CONFIRM".equals(input.readLine("输入 CONFIRM 执行，其余输入取消: "))) return 1;
            bootstrap.create(url, user, dbPassword, actor, login, password);
            input.print("首次管理员已创建。");
            return 0;
        } catch (RuntimeException failure) {
            input.print("引导失败；请检查输入、目标数据库和初始化状态。未输出凭据或底层错误详情。");
            return 1;
        } finally {
            if (dbPassword != null) Arrays.fill(dbPassword, '\0');
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }
    private static String text(String value) {
        if (value == null || value.isBlank() || !value.equals(value.strip()) || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        return value;
    }
    private static void validateUrl(String value) {
        if (!value.startsWith("jdbc:mysql://")) throw new IllegalArgumentException();
        var uri = URI.create(value.substring(5));
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawPath() == null || uri.getRawPath().length() < 2) throw new IllegalArgumentException();
    }
}
