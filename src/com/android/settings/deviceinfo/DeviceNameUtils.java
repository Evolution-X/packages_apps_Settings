/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settings.deviceinfo;

import android.os.SystemProperties;

import java.util.Locale;

public final class DeviceNameUtils {

    /**
     * Market name sources, most specific first. ro.product.marketname is not
     * derived from the partition props by init, so read those as well.
     */
    private static final String[] MARKET_NAME_PROPS = {
            "ro.product.marketname",
            "ro.product.odm.marketname",
            "ro.product.vendor.marketname",
            "ro.product.product.marketname",
            "ro.product.system_ext.marketname",
            "ro.product.system.marketname",
            "ro.vendor.oplus.market.name",
    };

    private DeviceNameUtils() {
        // Utility class
    }

    public static String sanitize(String value) {
        return value == null ? "" : value.trim();
    }

    /** Returns the first non-empty market name, or an empty string. */
    public static String getMarketName() {
        for (String prop : MARKET_NAME_PROPS) {
            String value = sanitize(SystemProperties.get(prop, ""));
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    /** Uppercases the first letter, leaving the rest as is (OnePlus, POCO). */
    public static String capitalize(String value) {
        String clean = sanitize(value);
        if (clean.isEmpty()) return clean;
        return clean.substring(0, 1).toUpperCase(Locale.ROOT) + clean.substring(1);
    }

    public static String prefixIfNeeded(String oem, String name) {
        String cleanOem = capitalize(oem);
        String cleanName = sanitize(name);

        if (cleanOem.isEmpty()) return capitalize(collapseRepeats(cleanName));

        String rest = stripLeadingOem(cleanOem, cleanName);
        if (!rest.equals(cleanName)) {
            // Keep the name's own casing of the OEM ("oneplus" + "OnePlus 9" -> "OnePlus 9").
            cleanOem = capitalize(cleanName.substring(0, cleanOem.length()));
        }
        rest = collapseRepeats(rest);
        return rest.isEmpty() ? cleanOem : cleanOem + " " + rest;
    }

    /** Drops every leading copy of the OEM from the name ("oneplus OnePlus9" -> "9"). */
    private static String stripLeadingOem(String oem, String name) {
        final int len = oem.length();
        String rest = name;
        while (rest.regionMatches(true, 0, oem, 0, len)
                && (rest.length() == len || !Character.isLetter(rest.charAt(len)))) {
            rest = trimSeparators(rest.substring(len));
        }
        return rest;
    }

    private static String trimSeparators(String value) {
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (!Character.isWhitespace(c) && c != '-' && c != '_') break;
            i++;
        }
        return value.substring(i);
    }

    /** Collapses consecutive repeated words, ignoring case ("POCO POCO F6" -> "POCO F6"). */
    private static String collapseRepeats(String value) {
        String clean = sanitize(value);
        if (clean.isEmpty()) return clean;

        StringBuilder out = new StringBuilder();
        String previous = null;
        for (String word : clean.split("\\s+")) {
            if (word.equalsIgnoreCase(previous)) continue;
            if (out.length() > 0) out.append(' ');
            out.append(word);
            previous = word;
        }
        return out.toString();
    }
}
