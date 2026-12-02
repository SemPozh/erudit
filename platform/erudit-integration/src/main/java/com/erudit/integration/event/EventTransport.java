package com.erudit.integration.event;

public interface EventTransport { void send(String topic,String key,String body) throws Exception; }
