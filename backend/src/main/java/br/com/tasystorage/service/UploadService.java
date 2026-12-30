package br.com.tasystorage.service;

import br.com.tasystorage.config.AttachmentCatalog;
import br.com.tasystorage.config.AttachmentCatalog.Entry;
import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.dto.*;
import br.com.tasystorage.tasy.storage.StorageClient;
import br.com.tasystorage.validation.FileValidator;
import org.springframework.stereotype.Service;

@Service
public class UploadService {
    private final AttachmentCatalog metadata;
    private final FileValidator validator;
    private final StorageClient client;

    public UploadService(AttachmentCatalog metadata, FileValidator validator, StorageClient client) {
        this.metadata = metadata;
        this.validator = validator;
        this.client = client;
    }

    public UploadResponse upload(UploadRequest input, Trace trace) {
        Entry destination = metadata.resolveForUpload(input.viewCode(), input.attribute(), input.panelCode());
        trace.panel = destination.panelCode();
        trace.view = destination.viewCode();
        trace.attribute = destination.attribute();
        byte[] bytes = validator.decode(input, trace);
        String path = client.upload(destination, input, bytes);
        return new UploadResponse(true, trace.id, path, input.fileName(), trace.mime, bytes.length, trace.elapsed());
    }
}
