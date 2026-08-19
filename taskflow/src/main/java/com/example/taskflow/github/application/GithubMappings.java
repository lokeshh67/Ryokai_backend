package com.example.taskflow.github.application;

import com.example.taskflow.github.domain.GithubInstallation;
import com.example.taskflow.github.domain.GithubCommit;
import com.example.taskflow.github.domain.GithubPullRequest;
import com.example.taskflow.github.domain.RepositoryConnection;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/**
 * Mappings between GitHub REST payloads and local entities.
 */
final class GithubMappings {

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private GithubMappings() {}

    private static String toJson(Object o) {
        try {
            return JSON.writeValueAsString(o);
        } catch (Exception e) {
            return String.valueOf(o);
        }
    }

    static GithubInstallation installationFromPayload(Map<String, Object> installation) {
        GithubInstallation entity = new GithubInstallation();
        entity.setInstallationId(asLong(installation.get("id")));
        Object account = installation.get("account");
        if (account instanceof Map<?, ?> accountMap) {
            entity.setAccountType(String.valueOf(accountMap.get("type")));
            entity.setAccountLogin(String.valueOf(accountMap.get("login")));
            entity.setAccountId(asLong(accountMap.get("id")));
        }
        return entity;
    }

    static RepositoryConnection repoFromPayload(Map<String, Object> repo, GithubInstallation installation) {
        RepositoryConnection entity = new RepositoryConnection();
        entity.setInstallation(installation);
        entity.setOwner(String.valueOf(repo.get("owner") instanceof Map<?, ?> m ? m.get("login") : repo.get("owner")));
        entity.setName(String.valueOf(repo.get("name")));
        entity.setFullName(String.valueOf(repo.get("full_name")));
        entity.setPrivateRepo(Boolean.TRUE.equals(repo.get("private")));
        entity.setDefaultBranch(repo.get("default_branch") != null ? String.valueOf(repo.get("default_branch")) : null);
        if (repo.get("permissions") instanceof Map<?, ?> perms) {
            entity.setPermissionsJson(toJson(perms));
        }
        entity.setSyncedAt(LocalDateTime.now());
        return entity;
    }

    static void applyPullRequestPayload(GithubPullRequest pr, Map<String, Object> payload, String repoFullName) {
        pr.setRepoFullName(repoFullName);
        pr.setPrNumber(asInt(payload.get("number")));
        pr.setTitle(String.valueOf(payload.getOrDefault("title", "")));
        pr.setState(String.valueOf(payload.getOrDefault("state", "open")));
        pr.setDraft(Boolean.TRUE.equals(payload.get("draft")));
        pr.setHtmlUrl(payload.get("html_url") != null ? String.valueOf(payload.get("html_url")) : null);
        pr.setHeadSha(extractSha(payload.get("head")));
        pr.setBaseBranch(extractRef(payload.get("base")));
        if (payload.get("user") instanceof Map<?, ?> user) {
            pr.setAuthorLogin(user.get("login") != null ? String.valueOf(user.get("login")) : null);
        }
        if (payload.get("additions") != null) pr.setAdditions(asInt(payload.get("additions")));
        if (payload.get("deletions") != null) pr.setDeletions(asInt(payload.get("deletions")));
        if (payload.get("changed_files") != null) pr.setChangedFiles(asInt(payload.get("changed_files")));
        pr.setCreatedAt(toLocalDateTime(payload.get("created_at")));
        pr.setUpdatedAt(toLocalDateTime(payload.get("updated_at")));
        pr.setMergedAt(toLocalDateTime(payload.get("merged_at")));
    }

    static void applyCommitPayload(GithubCommit commit, Map<String, Object> payload, String repoFullName, String branch) {
        commit.setRepoFullName(repoFullName);
        commit.setSha(String.valueOf(payload.get("sha")));
        commit.setBranch(branch);
        commit.setHtmlUrl(payload.get("html_url") != null ? String.valueOf(payload.get("html_url")) : null);
        commit.setAuthorLogin(payload.get("author") instanceof Map<?, ?> a && a.get("login") != null
                ? String.valueOf(a.get("login")) : null);
        commit.setAvatarUrl(payload.get("author") instanceof Map<?, ?> a && a.get("avatar_url") != null
                ? String.valueOf(a.get("avatar_url")) : null);
        if (payload.get("commit") instanceof Map<?, ?> c) {
            commit.setMessage(c.get("message") != null ? String.valueOf(c.get("message")) : null);
            if (c.get("author") instanceof Map<?, ?> ca) {
                commit.setAuthorName(ca.get("name") != null ? String.valueOf(ca.get("name")) : null);
                commit.setAuthorEmail(ca.get("email") != null ? String.valueOf(ca.get("email")) : null);
                commit.setCommittedAt(toLocalDateTime(ca.get("date")));
            }
        }
    }

    private static String extractSha(Object head) {
        if (head instanceof Map<?, ?> m && m.get("sha") != null) {
            return String.valueOf(m.get("sha"));
        }
        return null;
    }

    private static String extractRef(Object base) {
        if (base instanceof Map<?, ?> m && m.get("ref") != null) {
            return String.valueOf(m.get("ref"));
        }
        return null;
    }

    private static Long asLong(Object o) {
        if (o instanceof Number n) return n.longValue();
        return o != null ? Long.parseLong(String.valueOf(o)) : null;
    }

    private static Integer asInt(Object o) {
        if (o instanceof Number n) return n.intValue();
        return o != null ? Integer.parseInt(String.valueOf(o)) : null;
    }

    private static LocalDateTime toLocalDateTime(Object o) {
        if (o == null) return null;
        if (o instanceof String s) {
            try {
                Instant instant = Instant.parse(s);
                return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }
}
