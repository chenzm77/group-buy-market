package com.github.chenzm77.media.app.acl;

import java.util.Map;

public record SignedUrl(String url, long expiresAt, Map<String, String> requiredHeaders) {
}
