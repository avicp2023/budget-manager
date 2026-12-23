package com.avicp2023.budgetmanager;
/** CSV escaping with spreadsheet formula-prefix neutralization for text cells. */
public final class CsvSafety {
    private CsvSafety() { }
    public static String escape(String value) {
        if(value==null)value="";
        int first=0;
        while(first<value.length()&&Character.isWhitespace(value.charAt(first)))first++;
        if(first<value.length()&&"=+-@".indexOf(value.charAt(first))>=0)value="'"+value;
        return "\"" + value.replace("\"","\"\"") + "\"";
    }
}
