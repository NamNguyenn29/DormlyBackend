package com.example.DormlyBackend.support;

import com.fasterxml.jackson.databind.JsonNode;

/** HTTP status and parsed JSON body of one test request. */
public record ApiResult(int status, JsonNode body) {
}
