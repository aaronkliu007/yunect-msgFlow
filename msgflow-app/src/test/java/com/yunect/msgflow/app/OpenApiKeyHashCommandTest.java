package com.yunect.msgflow.app;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class OpenApiKeyHashCommandTest {
 @Test void hashesKeyWithoutPrintingItAndClearsInput(){
  char[] key="a-long-temporary-integration-key-123456789".toCharArray();var printed=new ArrayList<String>();
  var input=new OpenApiKeyHashCommand.Input(){public char[] readPassword(String prompt){return key;}public void print(String text){printed.add(text);}};
  assertEquals(0,OpenApiKeyHashCommand.run(input));assertEquals(1,printed.size());assertTrue(new Pbkdf2PasswordHasher().verify("a-long-temporary-integration-key-123456789".toCharArray(),printed.getFirst()));
  assertFalse(printed.getFirst().contains("temporary-integration"));for(char c:key)assertEquals('\0',c);
 }
 @Test void rejectsShortKeyWithoutProducingHash(){
  char[] key="short".toCharArray();var printed=new ArrayList<String>();var input=new OpenApiKeyHashCommand.Input(){public char[] readPassword(String prompt){return key;}public void print(String text){printed.add(text);}};
  assertEquals(1,OpenApiKeyHashCommand.run(input));assertTrue(printed.stream().noneMatch(s->s.startsWith("pbkdf2-sha256$")));for(char c:key)assertEquals('\0',c);
 }
}
