package io.github.massimilianopili.mcp.markdown;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@ConditionalOnProperty(name = "mcp.markdown.enabled", havingValue = "true")
@EnableConfigurationProperties(MarkdownProperties.class)
@Import(MarkdownTools.class)
public class MarkdownToolsAutoConfiguration {
}
