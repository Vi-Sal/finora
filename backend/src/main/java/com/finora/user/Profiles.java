package com.finora.user;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface Profiles extends JpaRepository<Profile, UUID> {
  Optional<Profile> findBySubject(String subject);
}
