// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.library;

import dev.brms.eris.plugin.loader.LibraryCoordinates;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.metadata.Metadata;
import org.eclipse.aether.repository.LocalArtifactRegistration;
import org.eclipse.aether.repository.LocalArtifactRequest;
import org.eclipse.aether.repository.LocalArtifactResult;
import org.eclipse.aether.repository.LocalMetadataRegistration;
import org.eclipse.aether.repository.LocalMetadataRequest;
import org.eclipse.aether.repository.LocalMetadataResult;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.LocalRepositoryManager;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * Refuses an artifact whose coordinates could leave the local repository, before the resolver turns
 * them into a file name. Maven Resolver 1.9.18's {@code DefaultLocalPathComposer} concatenates
 * groupId, artifactId, version, classifier and extension without a check, and a POM can name any of
 * them for a transitive dependency (ADR-026, hardening beyond Paper). Every path the resolver asks
 * this manager for goes through here, so declared, loader and POM-derived artifacts are all
 * covered.
 */
final class CheckedLocalRepositoryManager implements LocalRepositoryManager {

    private final LocalRepositoryManager delegate;

    CheckedLocalRepositoryManager(LocalRepositoryManager delegate) {
        this.delegate = delegate;
    }

    private static Artifact check(Artifact artifact) {
        LibraryCoordinates.requireSafe(
                artifact.getGroupId(),
                artifact.getArtifactId(),
                artifact.getBaseVersion(),
                artifact.getClassifier(),
                artifact.getExtension());
        LibraryCoordinates.requireSafe("version", artifact.getVersion());
        return artifact;
    }

    private static Metadata check(Metadata metadata) {
        LibraryCoordinates.requireSafe("groupId", metadata.getGroupId());
        LibraryCoordinates.requireSafe("artifactId", metadata.getArtifactId());
        LibraryCoordinates.requireSafe("version", metadata.getVersion());
        return metadata;
    }

    @Override
    public LocalRepository getRepository() {
        return delegate.getRepository();
    }

    @Override
    public String getPathForLocalArtifact(Artifact artifact) {
        return delegate.getPathForLocalArtifact(check(artifact));
    }

    @Override
    public String getPathForRemoteArtifact(
            Artifact artifact, RemoteRepository repository, String context) {
        return delegate.getPathForRemoteArtifact(check(artifact), repository, context);
    }

    @Override
    public String getPathForLocalMetadata(Metadata metadata) {
        return delegate.getPathForLocalMetadata(check(metadata));
    }

    @Override
    public String getPathForRemoteMetadata(
            Metadata metadata, RemoteRepository repository, String context) {
        return delegate.getPathForRemoteMetadata(check(metadata), repository, context);
    }

    @Override
    public LocalArtifactResult find(RepositorySystemSession session, LocalArtifactRequest request) {
        check(request.getArtifact());
        return delegate.find(session, request);
    }

    @Override
    public void add(RepositorySystemSession session, LocalArtifactRegistration registration) {
        check(registration.getArtifact());
        delegate.add(session, registration);
    }

    @Override
    public LocalMetadataResult find(RepositorySystemSession session, LocalMetadataRequest request) {
        check(request.getMetadata());
        return delegate.find(session, request);
    }

    @Override
    public void add(RepositorySystemSession session, LocalMetadataRegistration registration) {
        check(registration.getMetadata());
        delegate.add(session, registration);
    }
}
