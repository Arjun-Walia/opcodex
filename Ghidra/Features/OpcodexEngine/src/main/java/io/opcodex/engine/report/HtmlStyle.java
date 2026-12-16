/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.report;

/**
 * The HTML report's head: inline styles in the Opcodex light and dark themes, and a content
 * security policy that forbids scripts and every external load.
 */
final class HtmlStyle {

	static final String CSP = "default-src 'none'; style-src 'unsafe-inline'; img-src data:";

	private static final String CSS = """
		:root{color-scheme:light dark;--bg:#fafafa;--panel:#ffffff;--border:#e4e4e7;\
		--text:#18181b;--muted:#52525b;--accent:#2f6fe0;--danger:#b84a4a;--warn:#9a6b1f;\
		--ok:#3f8f5f}
		@media (prefers-color-scheme:dark){:root{--bg:#111214;--panel:#16171a;--border:#2a2b30;\
		--text:#ececee;--muted:#a1a1aa;--accent:#5b8def;--danger:#e07a7a;--warn:#d9b26a;\
		--ok:#6fbf8e}}
		*{box-sizing:border-box}
		body{margin:0;background:var(--bg);color:var(--text);\
		font:14px/1.55 'Segoe UI Variable','Segoe UI',system-ui,sans-serif}
		header,main{max-width:1180px;margin:0 auto;padding:0 32px}
		header{padding-top:40px;padding-bottom:16px;border-bottom:1px solid var(--border)}
		.kicker{margin:0;color:var(--accent);font-weight:600;font-size:12px;\
		letter-spacing:.06em;text-transform:uppercase}
		h1{margin:4px 0 6px;font-size:30px;line-height:1.2;word-break:break-all}
		h2{margin:36px 0 10px;font-size:18px}
		.meta{color:var(--muted);font-size:12.5px}
		code,td{font-family:'Cascadia Code','JetBrains Mono',ui-monospace,monospace}
		td{font-size:12.5px}
		.counts{display:flex;gap:10px;padding:0;margin:18px 0 0;list-style:none}
		.counts li{padding:6px 12px;border:1px solid var(--border);border-radius:8px;\
		background:var(--panel)}
		.table{overflow-x:auto;border:1px solid var(--border);border-radius:10px;\
		background:var(--panel)}
		table{border-collapse:collapse;width:100%}
		th,td{padding:7px 12px;text-align:left;vertical-align:top;\
		border-bottom:1px solid var(--border);overflow-wrap:anywhere}
		th{font-size:12px;color:var(--muted);font-weight:600}
		tr:last-child td{border-bottom:0}
		.sev{font-family:inherit;font-weight:600}
		.sev-high,.sev-high strong{color:var(--danger)}
		.sev-medium,.sev-medium strong{color:var(--warn)}
		.sev-low,.sev-low strong{color:var(--ok)}
		main{padding-bottom:48px}
		""";

	private HtmlStyle() {
	}

	/** Everything up to and including {@code <body>}; the title must already be escaped. */
	static String head(String escapedTitle) {
		return "<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">" +
			"<meta http-equiv=\"Content-Security-Policy\" content=\"" + CSP + "\">" +
			"<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
			"<meta name=\"referrer\" content=\"no-referrer\">" +
			"<title>" + escapedTitle + "</title><style>" + CSS + "</style></head><body>";
	}
}
