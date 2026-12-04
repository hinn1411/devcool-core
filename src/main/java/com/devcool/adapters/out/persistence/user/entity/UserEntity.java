package com.devcool.adapters.out.persistence.user.entity;

import com.devcool.domain.user.model.enums.Role;
import com.devcool.domain.user.model.enums.UserStatus;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Entity // Mark class as bean that can be persisted by Hibernate
@Table(
    name = "APP_USER",
    uniqueConstraints = {
      @UniqueConstraint(name = "uk_email", columnNames = "EMAIL"),
      @UniqueConstraint(name = "uk_username", columnNames = "USER_NAME")
    }) // Table mapping & constraints
@Getter
@Setter
public class UserEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "ID", nullable = false)
  private Long id;

  @Column(name = "USER_NAME", length = 20)
  private String username;

  @Column(name = "PASSWORD", length = 255)
  private String password;

  @Column(name = "EMAIL", length = 50)
  private String email;

  @Column(name = "EMAIL_VERIFIED")
  private Boolean emailVerified;

  @Column(name = "NAME", length = 50)
  private String name;

  @Column(name = "AVATAR", length = 255)
  private String avatar;

  @Column(name = "ROLE", nullable = false)
  @Enumerated(value = EnumType.STRING)
  private Role role;

  @Column(name = "STATUS", nullable = false)
  @Enumerated(value = EnumType.STRING)
  private UserStatus status;

  @Column(name = "LAST_LOGIN_TIME")
  private Instant lastLoginTime;

  @Column(name = "LAST_SEEN_AT")
  private Instant lastSeenAt;

  @Column(name = "TOKEN_VERSION")
  private Integer tokenVersion = 1;

  //    Bi-directional mapping
  //    @OneToMany(mappedBy = "senders", fetch = FetchType.LAZY)
  //    private List<FriendRequest> sendingRequests;
  //
  //    @OneToMany(mappedBy = "receivers", fetch = FetchType.LAZY)
  //    private List<FriendRequest> receivedRequests;

}
