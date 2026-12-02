package com.erudit.content;

import com.erudit.content.application.*;
import com.erudit.content.adapter.out.http.*;
import com.erudit.content.adapter.in.kafka.FileLifecycle;
import com.erudit.integration.event.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContentFilesTest {
    final UUID id=UUID.randomUUID(), owner=UUID.randomUUID();
    final ContentFiles.Links links=mock(ContentFiles.Links.class);
    final ContentFiles.MetadataQuery query=mock(ContentFiles.MetadataQuery.class);
    final ContentFiles files=new ContentFiles(query,links);
    @Test void checksOwnerTypeAndTombstoneBeforeAttaching() {
        files.validate(null,null,"ARTICLE"); verifyNoInteractions(links,query);
        assertStatus(401,()->files.validate(id,null,"ARTICLE"));
        assertStatus(400,()->files.validate(id,owner,"ARTICLE")); verifyNoInteractions(query);
        when(links.lock(id)).thenReturn(true);
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,owner,"image/png"));
        files.validate(id,owner,"ARTICLE"); files.validate(id,owner,"COMBINED");
        assertStatus(400,()->files.validate(id,owner,"VIDEO"));
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,owner,"video/mp4")); files.validate(id,owner,"VIDEO");
        assertStatus(400,()->files.validate(id,owner,"ARTICLE"));
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,owner,"audio/mpeg")); files.validate(id,owner,"AUDIO");
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,UUID.randomUUID(),"image/png"));
        assertStatus(403,()->files.validate(id,owner,"ARTICLE"));
        when(query.get(id,owner)).thenReturn(null); assertStatus(503,()->files.validate(id,owner,"ARTICLE"));
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(id,owner,null));
        assertStatus(503,()->files.validate(id,owner,"ARTICLE"));
        when(query.get(id,owner)).thenReturn(new ContentFiles.Metadata(UUID.randomUUID(),owner,"image/png"));
        assertStatus(503,()->files.validate(id,owner,"ARTICLE"));
    }
    @Test void sanitizesRemoteErrorsWithoutAllowingUnverifiedFiles() {
        FileClient client=mock(FileClient.class); var remote=new RemoteFiles(client);
        for(int status:new int[]{403,404,409,500}) {
            var request=feign.Request.create(feign.Request.HttpMethod.GET,"/metadata",Map.of(),null,java.nio.charset.StandardCharsets.UTF_8,null);
            doThrow(feign.FeignException.errorStatus("metadata",feign.Response.builder()
                    .status(status).reason("private infrastructure details").request(request).headers(Map.of()).build())).when(client).metadata(id,owner);
            assertStatus(status==403?403:status==500?503:400,()->remote.get(id,owner));
        }
        doThrow(new IllegalStateException("private URL")).when(client).metadata(id,owner); assertStatus(503,()->remote.get(id,owner));
        doReturn(new ContentFiles.Metadata(id,owner,"image/png")).when(client).metadata(id,owner);
        assertThat(remote.get(id,owner).id()).isEqualTo(id);
    }
    @Test void validatesLifecycleEnvelopeBeforeInboxEffect() {
        var inbox=mock(Inbox.class); var mapper=JsonMapper.builder().findAndAddModules().build();
        var listener=new FileLifecycle(files,inbox,mapper); var json=new EventJson(mapper);
        listener.receive(json.write(event("FileStored",1,"erudit-file",Map.of()))); verifyNoInteractions(inbox);
        assertThatThrownBy(()->listener.receive("bad json")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->listener.receive(json.write(event("FileDeleted",1,"other",Map.of())))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->listener.receive(json.write(event("FileDeleted",2,"erudit-file",Map.of())))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->listener.receive(json.write(event("FileDeleted",1,"erudit-file",Map.of())))).isInstanceOf(IllegalArgumentException.class);
    }
    EventEnvelope event(String type,int version,String producer,Map<String,Object> payload) {
        return new EventEnvelope(UUID.randomUUID(),type,version,Instant.now(),producer,null,owner,payload);
    }
    void assertStatus(int status,Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(FileLinkFailure.class,e->assertThat(e.status()).isEqualTo(status));
    }
}
