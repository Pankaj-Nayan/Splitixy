package com.splitixy.service;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClient.CallResponseSpec;
import org.springframework.ai.chat.client.ChatClient.ChatClientRequestSpec;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiSpendingInsightsServiceTest {

    @Test
    void acceptsQualitativeCommentaryWithoutFinancialFigures() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient client = mock(ChatClient.class);
        ChatClientRequestSpec request = mock(ChatClientRequestSpec.class);
        CallResponseSpec call = mock(CallResponseSpec.class);
        when(builder.build()).thenReturn(client);
        when(client.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(call);
        when(call.content()).thenReturn(
                "Food is your largest spending area. Consider reviewing recurring meal costs.");

        AiSpendingInsightsService service = new AiSpendingInsightsService(builder);

        AiSpendingInsightsService.AiResult result = service.generate(metrics());

        assertTrue(result.available());
        assertTrue(result.text().contains("Food"));
    }

    @Test
    void rejectsNumbersFromGeminiSoFinancialFiguresStayJavaCalculated() {
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient client = mock(ChatClient.class);
        ChatClientRequestSpec request = mock(ChatClientRequestSpec.class);
        CallResponseSpec call = mock(CallResponseSpec.class);
        when(builder.build()).thenReturn(client);
        when(client.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(call);
        when(call.content()).thenReturn("Food spending rose by 32%.");

        AiSpendingInsightsService service = new AiSpendingInsightsService(builder);

        AiSpendingInsightsService.AiResult result = service.generate(metrics());

        assertFalse(result.available());
        assertTrue(result.text().contains("temporarily unavailable"));
    }

    private SpendingInsightsDto metrics() {
        return new SpendingInsightsDto(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 21),
                new BigDecimal("1000.00"),
                new BigDecimal("300.00"),
                new BigDecimal("500.00"),
                new BigDecimal("500.00"),
                2,
                "Food",
                null,
                "No spending was recorded in either period.",
                false,
                "Not enough history.",
                false,
                false,
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }
}
