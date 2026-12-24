package br.com.tasystorage.service;

import br.com.tasystorage.config.IntegrationRegistry;
import br.com.tasystorage.config.IntegrationRegistry.Consumer;
import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.dto.*;
import br.com.tasystorage.tasy.storage.StorageClient;
import br.com.tasystorage.validation.FileValidator;
import org.springframework.stereotype.Service;

@Service
public class UploadService {
    private final IntegrationRegistry registry;
    private final FileValidator validator;
    private final StorageClient client;

    public UploadService(IntegrationRegistry registry, FileValidator validator, StorageClient client) {
        this.registry = registry;
        this.validator = validator;
        this.client = client;
    }

    public UploadResponse upload(Consumer consumer, UploadRequest input, Trace trace) {
        trace.panel = input.panelCode();
        trace.view = input.viewCode();
        var destination = registry.authorize(consumer, input);
        trace.attribute = destination.attribute();
        byte[] bytes = validator.decode(input, trace);
        String path = client.upload(destination, input, bytes);
        return new UploadResponse(true, trace.id, path, input.fileName(), trace.mime, bytes.length, trace.elapsed());
    }
}
