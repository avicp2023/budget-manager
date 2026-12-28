package com.avicp2023.budgetmanager;

/** CSV escaping with spreadsheet formula-prefix neutralization for text cells. */
public final class CsvSafety {
    private CsvSafety() { }

    public static String escape(String value) {
        if(value==null)value="";
        int offset=0;
        while(offset<value.length()) {
            int codePoint=value.codePointAt(offset);
            if(!isIgnorablePrefix(codePoint))break;
            offset+=Character.charCount(codePoint);
        }
        if(offset<value.length()&&"=+-@".indexOf(value.charAt(offset))>=0)
            value="'"+value;
        return "\"" + value.replace("\"","\\"\"") + "\"";
    }

    /**
     * Spreadsheet programs can normalize or discard leading whitespace,
     * controls, BOMs and zero-width formatting characters before deciding
     * whether a cell starts with a formula. Preserve the original text, but
     * treat those code points as ignorable for the detection check.
     */
    private static boolean isIgnorablePrefix(int codePoint) {
        int type=Character.getType(codePoint);
        return Character.isWhitespace(codePoint)
                || Character.isSpaceChar(codePoint)
                || Character.isISOControl(codePoint)
                || type==Character.FORMAT
                || type==Character.LINE_SEPARATOR
                || type==Character.PARAGRAPH_SEPARATOR;
    }
}
