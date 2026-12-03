package com.erudit.content.application;

import java.util.Set;
import java.util.UUID;

/** Immediate metadata query and a local tombstone lock prevent delete/attach races. */
public final class ContentFiles {
    public interface MetadataQuery { Metadata get(UUID id, UUID owner); }
    public interface Links { boolean lock(UUID id); void deleted(UUID id); }
    public record Metadata(UUID id,UUID ownerId,String contentType) { }
    private final MetadataQuery query;
    private final Links links;
    public ContentFiles(MetadataQuery query,Links links) { this.query=query; this.links=links; }
    public void validate(UUID id,UUID actor,String type) {
        if(id==null)return;
        if(actor==null)throw new FileLinkFailure(401,"Author context is required to attach a file");
        if(!links.lock(id))throw new FileLinkFailure(400,"File has been deleted");
        Metadata file=query.get(id,actor);
        if(file==null || !id.equals(file.id()))throw new FileLinkFailure(503,"File metadata is unavailable");
        if(file.contentType()==null)throw new FileLinkFailure(503,"File MIME metadata is unavailable");
        if(!actor.equals(file.ownerId()))throw new FileLinkFailure(403,"Cannot attach another user's file");
        boolean valid=switch(type) {
            case "AUDIO" -> "audio/mpeg".equals(file.contentType());
            case "VIDEO" -> "video/mp4".equals(file.contentType());
            default -> Set.of("image/png","image/jpeg","application/pdf","text/plain").contains(file.contentType());
        };
        if(!valid)throw new FileLinkFailure(400,"File MIME type is unsuitable for this content format");
    }
    public void deleted(UUID id) { links.deleted(id); }
}
