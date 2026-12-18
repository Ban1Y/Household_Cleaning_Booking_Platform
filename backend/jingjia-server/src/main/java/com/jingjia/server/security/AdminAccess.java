package com.jingjia.server.security;

import com.jingjia.common.error.*;
import com.jingjia.common.identity.Role;
import com.jingjia.server.user.*;
import org.springframework.stereotype.Component;

@Component
public class AdminAccess {

  private final UserMapper users;

  public AdminAccess(UserMapper users) {
    this.users = users;
  }

  public void require(long actor) {
    UserEntity u = users.findById(actor);
    if (u == null || !u.isEnabled()) throw ApiException.of(
      ErrorCode.UNAUTHENTICATED
    );
    if (u.getRole() != Role.ADMIN) throw ApiException.of(ErrorCode.FORBIDDEN);
  }
}
