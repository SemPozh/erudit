package com.erudit.integration.event;

import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Executes an effect once; duplicate event ids are acknowledged without repeating it. */
public final class Inbox {
    private final JdbcClient jdbc; private final TransactionTemplate transactions;
    public Inbox(JdbcClient jdbc,TransactionTemplate transactions){this.jdbc=jdbc;this.transactions=transactions;}
    public boolean consume(UUID eventId,String consumer,Consumer<EventEnvelope> effect,EventEnvelope event){
        return Boolean.TRUE.equals(transactions.execute(status->{
            int inserted=jdbc.sql("INSERT INTO event_inbox(event_id,consumer) VALUES(:id,:consumer) ON CONFLICT DO NOTHING")
                    .param("id",eventId).param("consumer",consumer).update();
            if(inserted==0)return false; effect.accept(event); return true;
        }));
    }
}
