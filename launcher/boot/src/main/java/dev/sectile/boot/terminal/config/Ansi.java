package dev.sectile.boot.terminal.config;

import java.util.Locale;

public final class Ansi {
  public static final String RESET = "\u001B[0m";
  public static final String CLEAR_LINE = "\u001B[K";
  public static final String CLEAR_BELOW = "\u001B[J";

  private static final char ESC = '\u001B';

  /**
   * Detected once: 24-bit color everywhere except macOS Terminal.app (unless it advertises
   * support).
   */
  private static final boolean TRUE_COLOR = detectTrueColor();

  private Ansi() {}

  /**
   * Converts an RGB color in {@code 0xRRGGBB} form into an ANSI foreground escape sequence. Uses
   * 24-bit TrueColor by default and falls back to xterm 256-color on terminals like macOS
   * Terminal.app.
   */
  public static String fg(int rgb, boolean bold) {
    int r = rgb >> 16 & 0xFF;
    int g = rgb >> 8 & 0xFF;
    int b = rgb & 0xFF;
    String style = bold ? "1;" : "";
    return TRUE_COLOR
      ? "\u001B[" + style + "38;2;" + r + ";" + g + ";" + b + "m"
      : "\u001B[" + style + "38;5;" + rgbToAnsi256(r, g, b) + "m";
  }

  /** Length of {@code text} ignoring CSI escape sequences ({@code ESC [ params inter final}). */
  public static int visibleLength(String text) {
    int n = text.length();
    int count = 0;
    int i = 0;
    while (i < n) {
      if (text.charAt(i) == ESC) {
        int end = csiEnd(text, i, n);
        if (end > 0) {
          i = end;
          continue;
        }
      }
      count++;
      i++;
    }
    return count;
  }

  /**
   * Returns the index right after the CSI sequence starting at {@code start}, or -1 if there is no
   * well-formed sequence there. Grammar: ESC '[' [0-9;]* [ -/]* [@-~]
   */
  private static int csiEnd(String s, int start, int n) {
    int j = start + 1;
    if (j >= n || s.charAt(j) != '[') return -1;
    j++;
    while (j < n) { // parameter bytes: digits and ';'
      char c = s.charAt(j);
      if ((c >= '0' && c <= '9') || c == ';') j++;
      else break;
    }
    while (j < n) { // intermediate bytes: 0x20-0x2F
      char c = s.charAt(j);
      if (c >= ' ' && c <= '/') j++;
      else break;
    }
    if (j < n) { // final byte: 0x40-0x7E
      char c = s.charAt(j);
      if (c >= '@' && c <= '~') return j + 1;
    }
    return -1;
  }

  private static boolean detectTrueColor() {
    String colorTerm = System.getenv("COLORTERM");
    if (colorTerm != null) {
      colorTerm = colorTerm.toLowerCase(Locale.ROOT);
      if (colorTerm.equals("truecolor") || colorTerm.equals("24bit")) return true;
    }
    return !"Apple_Terminal".equals(System.getenv("TERM_PROGRAM"));
  }

  private static int rgbToAnsi256(int r, int g, int b) {
    if (r == g && g == b) {
      if (r < 8) return 16;
      if (r > 248) return 231;
      return 232 + ((r - 8) * 24 + 123) / 247;
    }
    // Integer rounding of v / 255 * 5, no floating point needed.
    return 16 + 36 * level(r) + 6 * level(g) + level(b);
  }

  private static int level(int v) {
    return (v * 5 + 127) / 255;
  }
}
