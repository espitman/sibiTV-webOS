package com.sibitv.admin;

import java.util.regex.*;

final class EpisodeMatcher {
    private static final Pattern STANDARD = Pattern.compile("(?i)(?:^|[^a-z0-9])s(\\d{1,3})[ ._-]*e(\\d{1,4})(?!\\d)");
    private static final Pattern CROSS = Pattern.compile("(?i)(?:^|[^a-z0-9])(\\d{1,3})x(\\d{1,4})(?!\\d)");
    static int[] match(String path) {
        Matcher m = STANDARD.matcher(path);
        if (!m.find()) { m = CROSS.matcher(path); if (!m.find()) return null; }
        // A multi-episode file must be reviewed instead of silently assigned to its first episode.
        String remainder = path.substring(m.end());
        if (remainder.matches("(?i)^[ ._-]*e\\d+.*") || remainder.matches("(?i)^-\\d+.*")) return null;
        return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
    }
}
