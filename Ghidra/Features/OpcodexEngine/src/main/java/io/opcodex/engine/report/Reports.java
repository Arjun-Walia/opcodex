/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.report;

import java.util.List;

import io.opcodex.engine.report.ReportSections.Section;

/**
 * Renders a {@link ReportData} as Markdown or as one self-contained HTML file. Every string
 * from the program is escaped for its format; the HTML loads nothing from anywhere.
 */
public final class Reports {

	private static final int MAX_CELL = 400;

	private Reports() {
	}

	public static String markdown(ReportData data) {
		StringBuilder out = new StringBuilder();
		out.append("# Opcodex report: ").append(mdText(data.programName())).append("\n\n");
		out.append("Generated ").append(mdText(data.generatedAt())).append(" · program id `")
				.append(mdCode(data.programId())).append("`\n");
		for (Section section : ReportSections.build(data)) {
			out.append("\n## ").append(mdText(section.title())).append("\n\n");
			if (section.text() != null) {
				out.append(mdText(section.text())).append("\n\n");
			}
			if (!section.rows().isEmpty()) {
				mdTable(out, section);
			}
		}
		return out.toString();
	}

	private static void mdTable(StringBuilder out, Section section) {
		out.append('|');
		section.header().forEach(h -> out.append(' ').append(mdCell(h)).append(" |"));
		out.append("\n|");
		section.header().forEach(h -> out.append(" --- |"));
		out.append('\n');
		for (List<String> row : section.rows()) {
			out.append('|');
			row.forEach(cell -> out.append(' ').append(mdCell(cell)).append(" |"));
			out.append('\n');
		}
		if (section.omitted() > 0) {
			out.append("\n").append(section.omitted()).append(" more rows not shown.\n");
		}
	}

	/** Text that can't start Markdown or HTML syntax: one line, punctuation escaped. */
	static String mdText(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		for (char c : clip(text).toCharArray()) {
			if (c == '\r' || c == '\n' || c == '\t') {
				out.append(' ');
			}
			else if (c < 0x20 || c == 0x7f) {
				out.append(String.format("\\u%04x", (int) c));
			}
			else if (c == '<') {
				out.append("&lt;");
			}
			else if (c == '>') {
				out.append("&gt;");
			}
			else if (c == '&') {
				out.append("&amp;");
			}
			else if ("\\`*_[]|~".indexOf(c) >= 0) {
				out.append('\\').append(c);
			}
			else {
				out.append(c);
			}
		}
		return out.toString();
	}

	static String mdCell(String text) {
		return mdText(text);
	}

	private static String mdCode(String text) {
		return text == null ? "" : text.replaceAll("[^A-Za-z0-9-]", "");
	}

	private static String clip(String text) {
		return text.length() <= MAX_CELL ? text : text.substring(0, MAX_CELL) + "…";
	}

	public static String html(ReportData data) {
		StringBuilder out = new StringBuilder(HtmlStyle.head(esc("Opcodex report: " +
			data.programName())));
		out.append("<header><p class=\"kicker\">Opcodex report</p><h1>")
				.append(esc(data.programName())).append("</h1><p class=\"meta\">Generated ")
				.append(esc(data.generatedAt())).append(" · program id <code>")
				.append(esc(data.programId())).append("</code></p>");
		out.append(severityBar(data)).append("</header><main>");
		for (Section section : ReportSections.build(data)) {
			out.append("<section><h2>").append(esc(section.title())).append("</h2>");
			if (section.text() != null) {
				out.append("<p>").append(esc(section.text())).append("</p>");
			}
			if (!section.rows().isEmpty()) {
				htmlTable(out, section);
			}
			out.append("</section>");
		}
		return out.append("</main></body></html>\n").toString();
	}

	private static String severityBar(ReportData data) {
		if (data.scan() == null) {
			return "";
		}
		StringBuilder out = new StringBuilder("<ul class=\"counts\">");
		data.counts().forEach((severity, count) -> out.append("<li class=\"sev-")
				.append(severity).append("\"><strong>").append(count).append("</strong> ")
				.append(severity).append("</li>"));
		return out.append("</ul>").toString();
	}

	private static void htmlTable(StringBuilder out, Section section) {
		out.append("<div class=\"table\"><table><thead><tr>");
		section.header().forEach(h -> out.append("<th>").append(esc(h)).append("</th>"));
		out.append("</tr></thead><tbody>");
		boolean findings = section.title().equals("Findings");
		for (List<String> row : section.rows()) {
			out.append("<tr>");
			for (int i = 0; i < row.size(); i++) {
				String cell = row.get(i);
				if (findings && i == 0 && List.of("high", "medium", "low").contains(cell)) {
					out.append("<td><span class=\"sev sev-").append(cell).append("\">")
							.append(cell).append("</span></td>");
				}
				else {
					out.append("<td>").append(esc(clip(cell))).append("</td>");
				}
			}
			out.append("</tr>");
		}
		out.append("</tbody></table></div>");
		if (section.omitted() > 0) {
			out.append("<p class=\"meta\">").append(section.omitted())
					.append(" more rows not shown.</p>");
		}
	}

	/** Escapes text for HTML element content and quoted attribute values. */
	static String esc(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(text.length() + 16);
		for (char c : text.toCharArray()) {
			switch (c) {
				case '&' -> out.append("&amp;");
				case '<' -> out.append("&lt;");
				case '>' -> out.append("&gt;");
				case '"' -> out.append("&quot;");
				case '\'' -> out.append("&#39;");
				default -> {
					if (c < 0x20 && c != '\n' && c != '\t') {
						out.append("&#xfffd;");
					}
					else {
						out.append(c);
					}
				}
			}
		}
		return out.toString();
	}
}
