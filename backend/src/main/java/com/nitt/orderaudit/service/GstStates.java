package com.nitt.orderaudit.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** GST state codes used for place of supply. */
public final class GstStates {
    private static final String[][] S = {
        {"01","Jammu and Kashmir"},{"02","Himachal Pradesh"},{"03","Punjab"},{"04","Chandigarh"},{"05","Uttarakhand"},
        {"06","Haryana"},{"07","Delhi"},{"08","Rajasthan"},{"09","Uttar Pradesh"},{"10","Bihar"},{"11","Sikkim"},
        {"12","Arunachal Pradesh"},{"13","Nagaland"},{"14","Manipur"},{"15","Mizoram"},{"16","Tripura"},{"17","Meghalaya"},
        {"18","Assam"},{"19","West Bengal"},{"20","Jharkhand"},{"21","Odisha"},{"22","Chhattisgarh"},{"23","Madhya Pradesh"},
        {"24","Gujarat"},{"26","Dadra and Nagar Haveli and Daman and Diu"},{"27","Maharashtra"},{"28","Andhra Pradesh (old)"},
        {"29","Karnataka"},{"30","Goa"},{"31","Lakshadweep"},{"32","Kerala"},{"33","Tamil Nadu"},{"34","Puducherry"},
        {"35","Andaman and Nicobar Islands"},{"36","Telangana"},{"37","Andhra Pradesh"},{"38","Ladakh"}
    };
    private GstStates() {}

    public static List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String[] s : S) { Map<String, Object> m = new LinkedHashMap<>(); m.put("code", s[0]); m.put("name", s[1]); out.add(m); }
        return out;
    }

    public static String code(String code) { return code + " - " + name(code); }

    public static String name(String code) {
        for (String[] s : S) if (s[0].equals(code)) return s[1];
        return code;
    }
}
