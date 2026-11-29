package com.bank.rag.chat;

import java.util.Optional;

import com.bank.rag.config.AppProperties;
import lombok.extern.slf4j.Slf4j;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Spring AI 适配层。
 *
 * 默认关闭（app.llm.enabled=false），此时走可解释的抽取式回答；
 * 配置 LLM_ENABLED=true + LLM_API_KEY 后，切换到 DeepSeek/OpenAI 兼容模型。
 * 模型调用失败会自动降级，不影响演示与评测。
 */
@Slf4j
@Service
public class LlmService {

    private final ObjectProvider<ChatClient.Builder> builderProvider;
    private final AppProperties props;
    private volatile ChatClient chatClient;

    public LlmService(ObjectProvider<ChatClient.Builder> builderProvider, AppProperties props) {
        this.builderProvider = builderProvider;
        this.props = props;
    }

    public boolean enabled() {
        return props.getLlm().isEnabled();
    }

    public Optional<String> chat(String systemPrompt, String userPrompt) {
        if (!props.getLlm().isEnabled()) {
            return Optional.empty();
        }
        try {
            ChatClient client = client();
            if (client == null) {
                return Optional.empty();
            }
            String content = client.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .call()
                    .content();
            if (content == null || content.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(content.trim());
        } catch (Exception e) {
            log.warn("LLM 调用失败，降级为抽取式回答: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private ChatClient client() {
        if (chatClient == null) {
            synchronized (this) {
                if (chatClient == null) {
                    ChatClient.Builder builder = builderProvider.getIfAvailable();
                    if (builder == null) {
                        log.warn("Spring AI ChatClient.Builder 未装配");
                        return null;
                    }
                    chatClient = builder.build();
                }
            }
        }
        return chatClient;
    }
}
