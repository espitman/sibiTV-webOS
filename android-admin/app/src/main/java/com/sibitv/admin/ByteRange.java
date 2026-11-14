package com.sibitv.admin;

/** A single RFC 9110 byte range. Multipart ranges are deliberately rejected. */
final class ByteRange {
    final long start, end;
    ByteRange(long start, long end) { this.start = start; this.end = end; }
    long length() { return end - start + 1; }
    static ByteRange parse(String value, long size) {
        if (value == null) return new ByteRange(0, size - 1);
        if (size <= 0 || !value.startsWith("bytes=") || value.contains(",")) throw new IllegalArgumentException();
        String[] parts = value.substring(6).split("-", -1);
        if (parts.length != 2) throw new IllegalArgumentException();
        try {
            if (parts[0].isEmpty()) {
                long suffix = Long.parseLong(parts[1]);
                if (suffix <= 0) throw new IllegalArgumentException();
                return new ByteRange(Math.max(0, size - suffix), size - 1);
            }
            long start = Long.parseLong(parts[0]);
            long end = parts[1].isEmpty() ? size - 1 : Long.parseLong(parts[1]);
            if (start < 0 || start >= size || end < start) throw new IllegalArgumentException();
            return new ByteRange(start, Math.min(end, size - 1));
        } catch (NumberFormatException ex) { throw new IllegalArgumentException(ex); }
    }
}
