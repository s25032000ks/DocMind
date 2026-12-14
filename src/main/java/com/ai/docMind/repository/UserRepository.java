package com.ai.docMind.repository;

import com.ai.docMind.entity.Users;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<Users, Long> {
    Optional<Users> findByUserName(String userName);

    Optional<Users> findByEmail(String email);

    Boolean existsByUserName(String userName);
    Boolean existsByEmail(String email);
}
