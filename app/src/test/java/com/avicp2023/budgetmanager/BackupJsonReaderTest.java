package com.avicp2023.budgetmanager;
import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.assertEquals;
public class BackupJsonReaderTest {
    @Test public void preservesHebrewAndEmojiWhenUtf8BytesAreSplitAcrossReads() throws Exception {
        String original="{\"name\":\"עברית שלום 🛒📈\"}";
        byte[] bytes=original.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream oneByteAtATime=new ByteArrayInputStream(bytes) {
            @Override public synchronized int read(byte[] b,int off,int len) {
                return super.read(b,off,Math.min(1,len));
            }
        };
        assertEquals(original,BackupJsonReader.readUtf8(oneByteAtATime));
    }
    @Test(expected=IOException.class) public void rejectsNullStream() throws Exception {
        BackupJsonReader.readUtf8(null);
    }
}
