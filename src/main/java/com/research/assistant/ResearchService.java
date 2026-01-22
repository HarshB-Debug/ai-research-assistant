package com.research.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
public class ResearchService {

    private static final Logger logger = LoggerFactory.getLogger(ResearchService.class);

    @Value("${gemini.api.url}")
    private String geminiApiUrl;

    @Value("${gemini.api.key}")
    private String geminiApiKey;

    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    public ResearchService(WebClient.Builder webClientBuilder, ObjectMapper objectMapper) {
        this.webClient = webClientBuilder
                .defaultHeader("Content-Type", "application/json")
                .build();
        this.objectMapper = objectMapper;
    }

    public String processContent(ResearchRequest request) {
        // Validate request
        if (request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("Content cannot be empty");
        }
        if (request.getOperation() == null || request.getOperation().trim().isEmpty()) {
            throw new IllegalArgumentException("Operation cannot be empty");
        }

        String prompt = buildPrompt(request);
        logger.info("Processing request with operation: {}", request.getOperation());

        Map<String, Object> requestBody = Map.of(
                "contents", List.of(
                        Map.of("parts", List.of(Map.of("text", prompt)))
                )
        );

        String response;
        try {
            logger.debug("Calling Gemini API at: {}", geminiApiUrl);

            response = webClient.post()
                    .uri(geminiApiUrl)
                    .header("x-goog-api-key", geminiApiKey)
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(Duration.ofSeconds(30))
                    .block();

            logger.debug("Received response from Gemini API");

        } catch (WebClientResponseException e) {
            logger.error("Gemini API error: Status={}, Body={}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("Gemini API error: " + e.getResponseBodyAsString(), e);
        } catch (Exception e) {
            logger.error("Error calling Gemini API", e);
            throw new RuntimeException("Error calling Gemini API: " + e.getMessage(), e);
        }

        return extractTextFromResponse(response);
    }

    private String extractTextFromResponse(String response) {
        try {
            logger.debug("Parsing Gemini response");

            GeminiResponse geminiResponse = objectMapper.readValue(response, GeminiResponse.class);

            if (geminiResponse == null) {
                logger.error("Gemini response is null");
                return "Error: Empty response from Gemini API";
            }

            if (geminiResponse.getCandidates() == null || geminiResponse.getCandidates().isEmpty()) {
                logger.error("No candidates in response");
                return "Error: No candidates found in the Gemini response";
            }

            GeminiResponse.Candidate firstCandidate = geminiResponse.getCandidates().get(0);

            if (firstCandidate == null || firstCandidate.getContent() == null) {
                logger.error("Candidate content is null");
                return "Error: Candidate content is empty";
            }

            if (firstCandidate.getContent().getParts() == null ||
                    firstCandidate.getContent().getParts().isEmpty()) {
                logger.error("No parts in candidate content");
                return "Error: No text parts found in the response";
            }

            String text = firstCandidate.getContent().getParts().get(0).getText();

            if (text == null || text.trim().isEmpty()) {
                logger.error("Text in response is empty");
                return "Error: Empty text in response";
            }

            logger.info("Successfully extracted text from response");
            return text;

        } catch (Exception e) {
            logger.error("Error parsing Gemini response: {}", response, e);
            throw new RuntimeException("Error parsing Gemini response: " + e.getMessage() + ". Raw response: " + response, e);
        }
    }

    private String buildPrompt(ResearchRequest request) {
        StringBuilder prompt = new StringBuilder();

        switch (request.getOperation().toLowerCase().trim()) {
            case "summarize":
                prompt.append("Provide a concise and clear summary of the following text:\n\n");
                break;
            case "suggest":
                prompt.append("Based on the following text, suggest related research topics and further reading (use headings and bullet points):\n\n");
                break;
            default:
                throw new IllegalArgumentException("Unknown Operation: '" + request.getOperation() +
                        "'. Valid operations are: 'summarize' or 'suggest'");
        }

        prompt.append(request.getContent());
        return prompt.toString();
    }
}