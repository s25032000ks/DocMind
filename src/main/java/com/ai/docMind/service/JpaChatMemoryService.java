package com.ai.docMind.service;

import com.ai.docMind.entity.ChatMessages;
import com.ai.docMind.entity.Conversations;
import com.ai.docMind.entity.MessageType;
import com.ai.docMind.repository.ChatMessageRepository;
import com.ai.docMind.repository.ConversationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.springframework.data.domain.PageRequest;

@Service
@RequiredArgsConstructor
@Slf4j
public class JpaChatMemoryService implements ChatMemory {

    private final ChatMessageRepository chatMessageRepository;
    private final ConversationRepository conversationRepository;

    @Transactional
    @Override
    public void add(String conversationId, List<Message> messages) {
        if(messages.isEmpty())
            return;
        Conversations conversation = conversationRepository.findById(conversationId)
                .orElseGet(() -> {
                    log.warn("Conversation not found with conversationId: {} when adding messages. Creating new", conversationId);
                    return conversationRepository.save(
                            Conversations.builder()
                                    .id(conversationId)
                                    .title("New Conversation")
                                    //.createdAt(LocalDateTime.now())
                                    //.updatedAt(LocalDateTime.now())
                                    .build()
                    );
                });
        for (Message mssg: messages){
            MessageType mssgType = switch (mssg.getMessageType()){
                case USER -> MessageType.USER;
                case ASSISTANT -> MessageType.ASSISTANT;
                case SYSTEM -> MessageType.SYSTEM;
                default -> MessageType.TOOL;
            };

            ChatMessages chatMessage = ChatMessages.builder()
                    .conversation(conversation)
                    .messageType(mssgType)
                    .content(mssg.getText())
                    //.createdAt(LocalDateTime.now())
                    .build();

            chatMessageRepository.save(chatMessage);
        }

        //conversation.setUpdatedAt(LocalDateTime.now());
        conversationRepository.save(conversation);
    }

    @Transactional(readOnly = true)
    @Override
    public List<Message> get(String conversationId) {
        //List<ChatMessages> dbMssgs = chatMessageRepository.findAll();
        //List<ChatMessages> dbMssg = chatMessageRepository.findLastNMessages(conversationId, 5);
        List<ChatMessages> dbMssg = chatMessageRepository.findLastNMessages(conversationId, PageRequest.of(0, 5));

        if(dbMssg.isEmpty())
            return Collections.emptyList();

        //Collections.reverse(dbMssgs);
        dbMssg.sort(Comparator.comparing(ChatMessages::getCreatedAt));

        List<Message> messages = new ArrayList<>();
        for(ChatMessages chatMessage: dbMssg){
            switch (chatMessage.getMessageType()){
                case USER -> messages.add(new UserMessage(chatMessage.getContent()));
                case ASSISTANT -> messages.add(new AssistantMessage(chatMessage.getContent()));
                case SYSTEM -> messages.add(new SystemMessage(chatMessage.getContent()));
            }
        }
        return messages;
    }

    @Override
    public void clear(String conversationId) {
        chatMessageRepository.deleteByConversation_Id(conversationId);
    }
}
