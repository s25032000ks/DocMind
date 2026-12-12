package com.ai.docMind.repository;

import com.ai.docMind.entity.Conversations;
import com.ai.docMind.entity.Users;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ConversationRepository extends JpaRepository<Conversations, String> {


    List<Conversations> findByUserOrderByUpdatedAtDesc(Users user);

    Optional<Conversations> findByIdAndUser(String id, Users user);

    void deleteByIdAndUser(String id, Users user);
}
