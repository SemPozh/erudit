package com.erudit.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import com.erudit.user.application.InternalUserService;
import com.erudit.user.application.port.SocialRepository;
import com.erudit.user.application.port.UserEvents;
import com.erudit.user.application.port.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InternalUserEventsTest {
    @Test void publishesBlockedOnlyAfterRepositoryChangedUser(){
        var users=mock(UserRepository.class);var social=mock(SocialRepository.class);var events=mock(UserEvents.class);var id=UUID.randomUUID();
        var service=new InternalUserService(users,social,events);when(users.block(id)).thenReturn(true);
        assertThat(service.block(id)).isTrue();verify(events).blocked(id);
        var other=UUID.randomUUID();assertThat(service.block(other)).isFalse();verify(events,never()).blocked(other);
    }
}
