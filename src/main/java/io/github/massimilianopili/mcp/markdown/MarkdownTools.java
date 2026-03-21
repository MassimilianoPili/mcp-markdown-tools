package io.github.massimilianopili.mcp.markdown;

import com.vladsch.flexmark.ast.*;
import com.vladsch.flexmark.ext.tables.TablesExtension;
import com.vladsch.flexmark.ext.toc.TocExtension;
import com.vladsch.flexmark.html.HtmlRenderer;
import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Node;
import com.vladsch.flexmark.util.data.MutableDataSet;
import com.vladsch.flexmark.util.misc.Extension;
import io.github.massimilianopili.ai.reactive.annotation.ReactiveTool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.*;

@Service
@ConditionalOnProperty(name = "mcp.markdown.enabled", havingValue = "true")
public class MarkdownTools {

    private final Parser parser;
    private final HtmlRenderer htmlRenderer;
    private final FlexmarkHtmlConverter htmlToMd;

    public MarkdownTools() {
        List<Extension> extensions = List.of(TablesExtension.create(), TocExtension.create());
        MutableDataSet options = new MutableDataSet();
        options.set(Parser.EXTENSIONS, extensions);
        this.parser = Parser.builder(options).build();
        this.htmlRenderer = HtmlRenderer.builder(options).build();
        this.htmlToMd = FlexmarkHtmlConverter.builder(options).build();
    }

    @ReactiveTool(name = "markdown_to_html",
          description = "Converts Markdown text to HTML. Supports CommonMark, tables, and TOC.")
    public Mono<Map<String, Object>> toHtml(
            @ToolParam(description = "Markdown text to convert") String markdown) {
        return Mono.fromCallable(() -> {
            Node document = parser.parse(markdown);
            String html = htmlRenderer.render(document);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("html", html);
            result.put("htmlSize", html.length());
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("MD to HTML failed: " + e.getMessage()));
    }

    @ReactiveTool(name = "html_to_markdown",
          description = "Converts HTML to Markdown format.")
    public Mono<Map<String, Object>> fromHtml(
            @ToolParam(description = "HTML text to convert") String html) {
        return Mono.fromCallable(() -> {
            String md = htmlToMd.convert(html);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("markdown", md);
            result.put("markdownSize", md.length());
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("HTML to MD failed: " + e.getMessage()));
    }

    @ReactiveTool(name = "markdown_toc",
          description = "Generates a table of contents from Markdown headings.")
    public Mono<Map<String, Object>> toc(
            @ToolParam(description = "Markdown text") String markdown,
            @ToolParam(description = "Max heading depth to include (1-6, default: 3)", required = false) Integer maxDepth) {
        return Mono.fromCallable(() -> {
            Node document = parser.parse(markdown);
            int depth = (maxDepth != null && maxDepth > 0) ? Math.min(maxDepth, 6) : 3;
            List<Map<String, Object>> headings = new ArrayList<>();
            StringBuilder tocMd = new StringBuilder();

            document.getChildren().forEach(node -> collectHeadings(node, headings, tocMd, depth));

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("headings", headings);
            result.put("headingCount", headings.size());
            result.put("tocMarkdown", tocMd.toString());
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("TOC generation failed: " + e.getMessage()));
    }

    @ReactiveTool(name = "markdown_extract_section",
          description = "Extracts a specific section from Markdown by heading text (includes subsections).")
    public Mono<Map<String, Object>> extractSection(
            @ToolParam(description = "Markdown text") String markdown,
            @ToolParam(description = "Heading text to find (case-insensitive)") String heading) {
        return Mono.fromCallable(() -> {
            String[] lines = markdown.split("\n");
            StringBuilder section = new StringBuilder();
            boolean inSection = false;
            int sectionLevel = 0;

            for (String line : lines) {
                if (line.matches("^#{1,6}\\s+.*")) {
                    int level = line.indexOf(' ');
                    String headingText = line.substring(level).trim();

                    if (inSection && level <= sectionLevel) break;

                    if (headingText.equalsIgnoreCase(heading)) {
                        inSection = true;
                        sectionLevel = level;
                    }
                }
                if (inSection) {
                    section.append(line).append("\n");
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("heading", heading);
            result.put("found", inSection);
            result.put("content", section.toString().trim());
            result.put("lines", section.isEmpty() ? 0 : section.toString().trim().split("\n").length);
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("Section extraction failed: " + e.getMessage()));
    }

    @ReactiveTool(name = "markdown_extract_links",
          description = "Extracts all links and images from Markdown text.")
    public Mono<Map<String, Object>> extractLinks(
            @ToolParam(description = "Markdown text") String markdown) {
        return Mono.fromCallable(() -> {
            Node document = parser.parse(markdown);
            List<Map<String, String>> links = new ArrayList<>();
            List<Map<String, String>> images = new ArrayList<>();

            collectLinksAndImages(document, links, images);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("linkCount", links.size());
            result.put("links", links);
            result.put("imageCount", images.size());
            result.put("images", images);
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("Link extraction failed: " + e.getMessage()));
    }

    @ReactiveTool(name = "markdown_stats",
          description = "Returns statistics about a Markdown document (word count, headings, code blocks, links, images).")
    public Mono<Map<String, Object>> stats(
            @ToolParam(description = "Markdown text") String markdown) {
        return Mono.fromCallable(() -> {
            Node document = parser.parse(markdown);
            int headingCount = 0;
            int codeBlockCount = 0;
            int linkCount = 0;
            int imageCount = 0;
            int listItemCount = 0;

            for (Node node : document.getDescendants()) {
                if (node instanceof Heading) headingCount++;
                else if (node instanceof FencedCodeBlock || node instanceof IndentedCodeBlock) codeBlockCount++;
                else if (node instanceof Link) linkCount++;
                else if (node instanceof Image) imageCount++;
                else if (node instanceof ListItem) listItemCount++;
            }

            String text = markdown.replaceAll("```[\\s\\S]*?```", "").replaceAll("`[^`]+`", "")
                    .replaceAll("!?\\[.*?\\]\\(.*?\\)", "").replaceAll("#+ ", "")
                    .replaceAll("[*_~`>|\\-]", "").trim();
            int wordCount = text.isBlank() ? 0 : text.split("\\s+").length;

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("lines", markdown.split("\n").length);
            result.put("characters", markdown.length());
            result.put("words", wordCount);
            result.put("headings", headingCount);
            result.put("codeBlocks", codeBlockCount);
            result.put("links", linkCount);
            result.put("images", imageCount);
            result.put("listItems", listItemCount);
            return result;
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> errorMono("Stats failed: " + e.getMessage()));
    }

    // --- helpers ---

    private void collectHeadings(Node node, List<Map<String, Object>> headings,
                                  StringBuilder tocMd, int maxDepth) {
        if (node instanceof Heading h && h.getLevel() <= maxDepth) {
            String text = h.getText().toString();
            int level = h.getLevel();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("level", level);
            entry.put("text", text);
            headings.add(entry);

            String slug = text.toLowerCase().replaceAll("[^a-z0-9\\s-]", "").replaceAll("\\s+", "-");
            tocMd.append("  ".repeat(level - 1)).append("- [").append(text).append("](#").append(slug).append(")\n");
        }
        for (Node child : node.getChildren()) {
            collectHeadings(child, headings, tocMd, maxDepth);
        }
    }

    private void collectLinksAndImages(Node node, List<Map<String, String>> links, List<Map<String, String>> images) {
        if (node instanceof Link link) {
            Map<String, String> l = new LinkedHashMap<>();
            l.put("text", link.getText().toString());
            l.put("url", link.getUrl().toString());
            if (!link.getTitle().isBlank()) l.put("title", link.getTitle().toString());
            links.add(l);
        } else if (node instanceof Image img) {
            Map<String, String> i = new LinkedHashMap<>();
            i.put("alt", img.getText().toString());
            i.put("src", img.getUrl().toString());
            if (!img.getTitle().isBlank()) i.put("title", img.getTitle().toString());
            images.add(i);
        }
        for (Node child : node.getChildren()) {
            collectLinksAndImages(child, links, images);
        }
    }

    private Mono<Map<String, Object>> errorMono(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", message);
        return Mono.just(m);
    }
}
