package com.erudit.user.application;

import com.erudit.user.domain.User;
import com.erudit.user.domain.UserSettings;
import com.erudit.user.application.port.UserRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import com.erudit.user.application.port.Passwords;
import com.erudit.user.application.port.UserEvents;

@RequiredArgsConstructor
public class UserService {
    public static final String DEMO_VERIFICATION_TOKEN = "demo-verification-token";
    private final UserRepository repository;
    private final Passwords passwordEncoder;
    private final UserEvents events;
    public User register(String email,String name,String password,String role){var user=repository.create(email.trim().toLowerCase(),name.trim(),passwordEncoder.encode(password),role,DEMO_VERIFICATION_TOKEN,OffsetDateTime.now().plusHours(24));events.created(user);return user;}
    public void verify(String token){if(!repository.verify(token))throw new IllegalArgumentException("Verification token is invalid or expired");}
    public User get(UUID id){return repository.get(id).orElseThrow(()->new IllegalArgumentException("User not found"));}
    public Page search(String query,int page,int size){if(page<0||size<1||size>50)throw new IllegalArgumentException("Invalid page or size");return new Page(repository.search(query,page,size),repository.count(query));}
    public User update(UUID id,String name){return repository.update(id,name.trim());}
    public void delete(UUID id){var user=get(id);repository.delete(id);events.deleted(user);}
    public UserSettings settings(UUID id){return repository.settings(id);}
    public UserSettings settings(UUID id,String locale,int goal){return repository.save(new UserSettings(id,locale,goal));}
    public record Page(List<User> items,long total) {}
}
