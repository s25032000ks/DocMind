package com.ai.docMind.repository;

import com.ai.docMind.entity.ChatMessages;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.data.domain.Pageable;
import java.util.List;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessages, Long> {
    List<ChatMessages> findByConversation_IdOrderByCreatedAtDesc(String conversationId);

    /* using native query
    @Query(value = "SELECT * FROM chat_messages WHERE conversation_id = :conversationId ORDER BY created_at DESC LIMIT :lastN", nativeQuery = true)
    List<ChatMessages> findLastNMessages(@Param("conversationId") String conversationId, @Param("lastN") int lastN);
    */

    //using JPQL
    @Query("SELECT cm FROM ChatMessages cm WHERE cm.conversation.id = :conversationId ORDER BY cm.createdAt DESC")
    List<ChatMessages> findLastNMessages(@Param("conversationId") String conversationId, Pageable pageable);

    //using method name
    List<ChatMessages> findTop5ByConversation_IdOrderByCreatedAtDesc(String conversationId);

    void deleteByConversation_Id(String conversationId);
}
