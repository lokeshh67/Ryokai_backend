package com.example.taskflow.project.dto;

/** Body for PUT /api/v1/projects/{projectId}/github-repos. */
public class LinkGithubRepoRequest {

    private String repoFullName;

    public LinkGithubRepoRequest() {}

    public String getRepoFullName() {
        return repoFullName;
    }

    public void setRepoFullName(String repoFullName) {
        this.repoFullName = repoFullName;
    }
}