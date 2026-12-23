package com.avicp2023.budgetmanager;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
/** Decodes UTF-8 continuously across arbitrary input-stream read boundaries. */
public final class BackupJsonReader {
    private BackupJsonReader() { }
    public static String readUtf8(InputStream input) throws IOException {
        if(input==null)throw new IOException("לא ניתן לפתוח את קובץ הגיבוי");
        StringBuilder result=new StringBuilder();
        InputStreamReader reader=new InputStreamReader(input,StandardCharsets.UTF_8);
        char[] buffer=new char[4096];int count;
        while((count=reader.read(buffer))!=-1)result.append(buffer,0,count);
        if(result.length()>0&&result.charAt(0)=='\uFEFF')result.deleteCharAt(0);
        return result.toString();
    }
}
