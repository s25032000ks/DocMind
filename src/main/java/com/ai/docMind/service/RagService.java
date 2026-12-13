package com.ai.docMind.service;

import com.ai.docMind.config.AppProperties;
import com.ai.docMind.dto.*;
import com.ai.docMind.entity.Conversations;
import com.ai.docMind.entity.Users;
import com.ai.docMind.repository.ConversationRepository;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagService {

    private final VectorStore vectorStore;
    private final AppProperties appProperties;
    private final ChatClient chatClient;
    private final ConversationRepository conversationRepository;

    public SearchResultDTO searchSimilarChunks(SearchRequestDTO searchRequestDTO, Users user){
        List<Document> matchedDocs = retrieveRelevantDocument(searchRequestDTO.query(),
                                                              searchRequestDTO.documentId(),
                                                              searchRequestDTO.topK(),
                                                              searchRequestDTO.similaritySearch(),
                                                              user);

        List<CitationDTO> citationDTOList = matchedDocs.stream().map(this::mapToCitation).toList();
        return SearchResultDTO.builder()
                .query(searchRequestDTO.query())
                .totalMatches(citationDTOList.size())
                .matches(citationDTOList)
                .build();
    }

    private CitationDTO mapToCitation(Document document) {
        Map<String, Object> meta = document.getMetadata();

        UUID docId = null;
        if(meta.get("documentId") != null){
            try {
                docId = UUID.fromString(meta.get("documentId").toString());
            } catch (Exception ignore){}
        }

        Integer chunkIndex = null;
        if(meta.get("chunkIndex") instanceof Number n){
            chunkIndex = n.intValue();
        }

        Integer pagenumber = null;
        if(meta.get("pageNumber") instanceof Number n){
            pagenumber = n.intValue();
        } else if(meta.get("page_number") instanceof Number n){
            pagenumber = n.intValue();
        }

        Double score = null;
        if(meta.get("distance") instanceof Number n){
            score = 1.0 - n.doubleValue();
        }

        return CitationDTO.builder()
                .documentId(docId)
                .fileName((String) meta.getOrDefault("fileName", "Unknown"))
                .chunkIndex(chunkIndex)
                .similarityScore(score)
                .pageNumber(pagenumber)
                .snippet(document.getText())
                .metadata(meta)
                .build();
    }

    private List<Document> retrieveRelevantDocument(@NotBlank(message = "Query cannot be blank") String query, UUID documentId, Integer topK, Double similaritySearch, Users user) {
        int effectiveTopK = (topK != null && topK > 0) ? topK : appProperties.getRag().getTopK();
        double effectiveSimilaritySearch = (similaritySearch != null && similaritySearch > 0.0) ? similaritySearch : appProperties.getRag().getSimilarityThreshold();

        SearchRequest.Builder searchRequestBuilder = SearchRequest.builder()
                .query(query)
                .topK(effectiveTopK)
                .similarityThreshold(effectiveSimilaritySearch);

        FilterExpressionBuilder filterExpressionBuilder = new FilterExpressionBuilder();
        Filter.Expression expression;
        if (documentId != null){
            log.info("Filtering from document based on userId: {} and documentId: {}", user.getUserId(), documentId);
            expression = filterExpressionBuilder
                    .and(
                            filterExpressionBuilder.eq("userId", user.getUserId().toString()),
                            filterExpressionBuilder.eq("documentId", documentId.toString())
                    )
                    .build();
        } else {
            log.info("Filtering from document based on only userId: {}", user.getUserId());
            expression = filterExpressionBuilder.eq("userId", user.getUserId()).build();
        }
        searchRequestBuilder.filterExpression(expression);
        try{
            List<Document> documentList = vectorStore.similaritySearch(searchRequestBuilder.build());
            log.info("Retrieved: {} chunks for query: '{}' (scoped docId: {})", documentList.size(), query, documentId);
            return documentList;
        } catch (Exception e){
            log.error("Similarity Search failed for query: '{}'", query, e);
            return Collections.emptyList();
        }
    }

    public ChatResponseDTO askQuestions(ChatRequestDTO chatRequest, Users user){
        long startTime = System.currentTimeMillis();
        log.info("Processing Query: '{}', scoped docId: {}", chatRequest.question(), chatRequest.documentId());

        String conversationId = chatRequest.conversationId() != null ? chatRequest.conversationId() : UUID.randomUUID().toString();
        ensureConversationExist(conversationId, user, chatRequest.question());
        List<Document> similarDocument = this.retrieveRelevantDocument(chatRequest.question(),
                                                                        chatRequest.documentId(),
                                                                        chatRequest.topK(),
                                                                        chatRequest.minSimilarity(),
                                                                        user);

        List<CitationDTO> citationList = similarDocument.stream().map(this::mapToCitation).toList();

        String contextText = buildContextText(similarDocument);
        //String prompt = buildPrompt(chatRequest.question(), contextText);

        String response = this.chatClient.prompt()
                .system(sys -> sys.param("doc_context", contextText))
                .user(chatRequest.question())
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, chatRequest.conversationId()))
                .call()
                .content();

        long responseTime = System.currentTimeMillis() - startTime;
        log.info("Completed Q&A in {} ms with {} citations", responseTime, citationList.size());

        return ChatResponseDTO.builder()
                .answer(response)
                .conversationId(chatRequest.conversationId() != null ? chatRequest.conversationId() : UUID.randomUUID().toString())
                .citationList(citationList)
                .responseTimeMs(responseTime)
                .build();
    }

    private void ensureConversationExist(String conversationId, Users user, @NotBlank(message = "Question cannot be empty") String question) {
        conversationRepository.findByIdAndUser(conversationId, user)
                .orElseGet(() ->{
                    String title = question.length() > 50 ? question.substring(0, 45) + "....." : question;
                    return conversationRepository.save(
                         Conversations.builder()
                                 .id(conversationId)
                                 .title(title)
                                 .user(user)
                                 //.updatedAt(LocalDateTime.now())
                                 //.createdAt(LocalDateTime.now())
                                 .build()
                    );
                });
    }

    public Flux<String> streamQuestionAnswer(ChatRequestDTO chatRequest, Users user){
        log.info("Streaming Query: '{}'", chatRequest.question());

        String conversationId = chatRequest.conversationId() != null ? chatRequest.conversationId() : UUID.randomUUID().toString();
        ensureConversationExist(conversationId, user, chatRequest.question());

        List<Document> similarDocument = this.retrieveRelevantDocument(chatRequest.question(),
                chatRequest.documentId(),
                chatRequest.topK(),
                chatRequest.minSimilarity(), user);

        String contextText = buildContextText(similarDocument);
        String prompt = buildPrompt(chatRequest.question(), contextText);

        return chatClient.prompt()
                .system(sys -> sys.param("doc_context", contextText))
                .user(chatRequest.question())
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, chatRequest.conversationId()))
                .stream()
                .content()
                .concatWith(Flux.just("[DONE]"));
    }

    private String buildPrompt(@NotBlank(message = "Question cannot be empty") String question, String contextText) {

        if (contextText != null && !contextText.isBlank()) {
            return String.format("""
                           Document Context:
                           ---------------------
                           %s
                           ---------------------
                           User Message / Question: %s
                           Instructions:
                           - If the user's question relates to the document context above, prioritize answering using that context and reference key sections.
                           - If the user is asking a general question, greeting, or discussing topics beyond the document context, respond helpfully and conversationally using your general knowledge while weaving in relevant document context if applicable
                    """,
                    contextText, question);
        } else {
            return String.format("""
                       User Message / Question:
                       %s
                       Instructions:
                          - Respond helpfully, accurately, and conversationally to the user's message using your broad knowledge base.
                    
                    """,
                    question);
        }

    }

    private String buildContextText(List<Document> similarDocument) {
        if(similarDocument == null || similarDocument.isEmpty())
            return "";

        return similarDocument.stream()
                .map(doc -> {
                    String fileName = (String) doc.getMetadata().getOrDefault("fileName", "Unknown File");
                    Object page = doc.getMetadata().getOrDefault("pageNumber", "N/A");
                    return String.format("[Score: %s | Page: %s]\n%s", fileName, page, doc.getText());
                })
                .collect(Collectors.joining("\n\n---\n\n"));
    }
}
