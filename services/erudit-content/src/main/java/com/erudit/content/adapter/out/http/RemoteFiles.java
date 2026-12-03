package com.erudit.content.adapter.out.http;

import com.erudit.content.application.*;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public final class RemoteFiles implements ContentFiles.MetadataQuery {
    private final FileClient client;
    public RemoteFiles(FileClient client) { this.client=client; }
    public ContentFiles.Metadata get(UUID id,UUID owner) {
        try { return client.metadata(id,owner); }
        catch(feign.FeignException error) {
            if(error.status()==403)throw new FileLinkFailure(403,"Cannot attach another user's file");
            if(error.status()==404 || error.status()==409)throw new FileLinkFailure(400,"File is missing, deleted or not ready");
            throw new FileLinkFailure(503,"File service is temporarily unavailable");
        } catch(RuntimeException error) { throw new FileLinkFailure(503,"File service is temporarily unavailable"); }
    }
}
