package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.entity.information.UserDocument;
import com.example.DormlyBackend.policy.InvoiceAccessPolicy;
import org.springframework.security.access.prepost.PreAuthorize;
import com.example.DormlyBackend.repository.UserDocumentRepository;
import com.example.DormlyBackend.service.UserDocumentFileStorageService;
import com.example.DormlyBackend.storage.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@RestController
@RequiredArgsConstructor
public class FileServeController {

    private final UserDocumentRepository documentRepo;
    private final FileStorageService fileStorage;
    private final InvoiceAccessPolicy accessPolicy;

    @PreAuthorize("hasAnyRole('ADMIN','STAFF','USER')")
    @GetMapping("/uploads/user-documents/{filename}")
    public ResponseEntity<Resource> serveFile(
            @PathVariable String filename) throws IOException {

        // 1. Find document by fileUrl (exact) with fallback to suffix
        String fileUrl = "/uploads/user-documents/" + filename;

        UserDocument doc = documentRepo.findByFileUrlWithUser(fileUrl)
                .orElseGet(() -> {
                    // fallback for cases where DB stored value doesn't match prefix exactly
                    String suffix = filename;
                    return documentRepo.findByFileUrlWithUserBySuffix(suffix)
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
                });

        UserPrincipal userPrincipal = currentUserPrincipal();

        // 2. Owner or staff/admin check
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!accessPolicy.canViewOwner(doc.getUser().getId(), userPrincipal.getId(),
                accessPolicy.isOperator(authentication))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        // 3. Load through the shared storer, which owns the traversal guard
        Resource resource = fileStorage.load(UserDocumentFileStorageService.SUBDIR, filename);
        if (!resource.exists() || !resource.isReadable()) {
            return ResponseEntity.notFound().build();
        }

        String contentType = Files.probeContentType(Path.of(resource.getURI()));
        if (contentType == null)
            contentType = "application/octet-stream";

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .body(resource);
    }

    private UserPrincipal currentUserPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Object principal = auth.getPrincipal();
        if (principal instanceof UserPrincipal up) {
            return up;
        }
        throw new IllegalStateException("Unsupported principal type: " + principal);
    }
}