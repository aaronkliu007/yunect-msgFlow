package com.yunect.msgflow.app;

import java.io.Console;
import java.util.Arrays;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;

/** 将运维输入的产品接入密钥转换为配置用哈希，不记录或回显原始密钥。 */
public final class OpenApiKeyHashCommand {
    interface Input { char[] readPassword(String prompt); void print(String value); }
    private OpenApiKeyHashCommand() { }
    public static void main(String[] args) {
        if(args.length==1 && "--plan".equals(args[0])){System.out.println("从交互控制台读取接入密钥，只输出供 msgFlow 配置的哈希。");return;}
        Console console=System.console();if(args.length!=0||console==null){System.err.println("需要交互式控制台；不接受命令行密钥或重定向输入。");System.exit(2);return;}
        int result=run(new Input(){public char[] readPassword(String prompt){return console.readPassword("%s",prompt);}public void print(String value){console.printf("%s%n",value);}});
        if(result!=0)System.exit(result);
    }
    static int run(Input input){
        char[] key=null;
        try{
            key=input.readPassword("输入产品接入密钥（至少 32 个可见 ASCII 字符）: ");
            if(key==null||key.length<32||key.length>512)throw new IllegalArgumentException();
            for(char c:key)if(c<33||c>126)throw new IllegalArgumentException();
            input.print(new Pbkdf2PasswordHasher().hash(key));return 0;
        }catch(RuntimeException invalid){input.print("无法生成哈希，请检查密钥长度和字符。");return 1;}
        finally{if(key!=null)Arrays.fill(key,'\0');}
    }
}
