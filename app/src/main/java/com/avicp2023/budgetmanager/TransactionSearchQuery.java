package com.avicp2023.budgetmanager;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Parses ambiguous transaction-search input as date, amount, or both. */
public final class TransactionSearchQuery {
    public enum Mode { TEXT, DATE, AMOUNT, DATE_OR_AMOUNT }
    public final String value;
    public final Mode mode;
    public final String exactDate;
    public final Long amountCents;
    private TransactionSearchQuery(String value,Mode mode,String date,Long cents) {
        this.value=value;this.mode=mode;this.exactDate=date;this.amountCents=cents;
    }
    public static TransactionSearchQuery parse(String raw) {
        String value=MoneyParser.normalizeInvisibleCharacters(raw).trim();
        boolean forceDate=value.startsWith("תאריך:");
        boolean forceAmount=value.startsWith("סכום:")||value.startsWith("₪");
        if(forceDate)value=value.substring("תאריך:".length()).trim();
        else if(value.startsWith("סכום:"))value=value.substring("סכום:".length()).trim();
        else if(value.startsWith("₪"))value=value.substring(1).trim();
        if(value.isEmpty())return new TransactionSearchQuery(value,Mode.TEXT,null,null);
        String date=forceAmount?null:DateFormats.toIso(value);
        Long cents=forceDate?null:parseAmount(value);
        if(forceDate)return new TransactionSearchQuery(value,date==null?Mode.TEXT:Mode.DATE,date,null);
        if(forceAmount)return new TransactionSearchQuery(value,cents==null?Mode.TEXT:Mode.AMOUNT,null,cents);
        if(date!=null&&cents!=null)return new TransactionSearchQuery(value,Mode.DATE_OR_AMOUNT,date,cents);
        if(date!=null)return new TransactionSearchQuery(value,Mode.DATE,date,null);
        if(cents!=null)return new TransactionSearchQuery(value,Mode.AMOUNT,null,cents);
        return new TransactionSearchQuery(value,Mode.TEXT,null,null);
    }
    private static Long parseAmount(String input) {
        String value=input.replace("₪","").replace(",","").replace(" ","").trim();
        if(!value.matches("[0-9]+(\\.[0-9]{1,2})?"))return null;
        try{return new BigDecimal(value).setScale(2,RoundingMode.HALF_UP).movePointRight(2).longValueExact();}
        catch(Exception invalid){return null;}
    }
}
