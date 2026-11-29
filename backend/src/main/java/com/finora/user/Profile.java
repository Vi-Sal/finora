package com.finora.user;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "users")
public class Profile {
  @Id public UUID id;

  public String username;

  @Column(name = "full_name")
  public String name;

  public String picture;
  public String status;

  protected Profile() {}
}
