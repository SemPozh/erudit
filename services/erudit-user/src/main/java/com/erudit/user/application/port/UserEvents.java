package com.erudit.user.application.port;

import com.erudit.user.domain.User;
import java.util.UUID;

public interface UserEvents {
    void created(User user);
    void blocked(UUID userId);
    void deleted(User user);
}
