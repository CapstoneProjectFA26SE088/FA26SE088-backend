package com.fa26se088.filmlink.dto.common.profile;

/**
 * BR-71 (UC77): profile scan + in. Lưu dạng jsonb ở {@code film_labs.default_scan_print_profile};
 * phần {@code scan} được chép vào {@code film_rolls.scan_profile}, phần {@code print} vào {@code
 * order_print_lines.print_profile}.
 */
public record ScanPrintProfile(ScanProfile scan, PrintProfile print) {}
