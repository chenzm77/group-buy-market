package com.github.chenzm77.media.integration;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.github.chenzm77.media.api.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.dto.UploadTicketDTO;
import com.github.chenzm77.media.app.asset.MediaApplicationService;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import com.github.chenzm77.media.domain.service.impl.MediaDomainServiceImpl;
import com.github.chenzm77.media.infrastructure.adapter.oss.AliyunOssObjectStorageProvider;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class MediaOssManualIntegrationTest {

    private static final String DEFAULT_ENDPOINT = "https://oss-cn-beijing.aliyuncs.com";
    private static final String DEFAULT_REGION = "cn-beijing";
    private static final String DEFAULT_PUBLIC_BUCKET = "gbm-media-public";
    private static final String DEFAULT_PRIVATE_BUCKET = "gbm-media-private";
    private static final String DEFAULT_PUBLIC_BASE_URL =
            "https://gbm-media-public.oss-cn-beijing.aliyuncs.com";

    @Test
    void uploadsLocalImageWithCurlAndConfirmsIt() throws Exception {
        assumeTrue("true".equalsIgnoreCase(System.getenv("MEDIA_OSS_IT")),
                "Set MEDIA_OSS_IT=true to run the real OSS upload test");

        Path imagePath = Paths.get(requireEnvironment("MEDIA_TEST_IMAGE_PATH"))
                .toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(imagePath), "Image file does not exist: " + imagePath);

        String endpoint = environmentOrDefault("ALIYUN_OSS_ENDPOINT", DEFAULT_ENDPOINT);
        String region = environmentOrDefault("ALIYUN_OSS_REGION", DEFAULT_REGION);
        String publicBucketName = environmentOrDefault(
            "ALIYUN_OSS_PUBLIC_BUCKET_NAME", DEFAULT_PUBLIC_BUCKET);
        String privateBucketName = environmentOrDefault(
            "ALIYUN_OSS_PRIVATE_BUCKET_NAME", DEFAULT_PRIVATE_BUCKET);
        String publicBaseUrl = environmentOrDefault("ALIYUN_OSS_PUBLIC_BASE_URL", DEFAULT_PUBLIC_BASE_URL);
        String contentType = environmentOrDefault("MEDIA_TEST_CONTENT_TYPE", inferContentType(imagePath));
        String usage = environmentOrDefault("MEDIA_TEST_USAGE", "AVATAR");
        StorageScope storageScope = MediaUsage.fromCode(usage).getStorageScope();
        Long ownerId = Long.valueOf(environmentOrDefault("MEDIA_TEST_OWNER_ID", "10001"));

        OSS ossClient = createOssClient(endpoint, region);
        try {
            MediaApplicationService mediaApplicationService = createApplicationService(
                    ossClient, endpoint, publicBucketName, privateBucketName, publicBaseUrl);

            UploadTicketDTO ticket = mediaApplicationService.createUpload(ownerId,
                    CreateUploadCommandDTO.builder()
                            .fileName(imagePath.getFileName().toString())
                            .contentType(contentType)
                            .size(Files.size(imagePath))
                            .usage(usage)
                            .build());

            System.out.println("assetId  : " + ticket.getAssetId());
            String uploadResponse = uploadWithCurl(imagePath, ticket);
            assertTrue(uploadResponse.endsWith("HTTP_STATUS:200"), "curl upload failed: " + uploadResponse);

            UploadConfirmationDTO confirmation = mediaApplicationService.confirmUpload(
                    ownerId, ConfirmUploadCommandDTO.builder().assetId(ticket.getAssetId()).build());

            assertEquals(ticket.getAssetId(), confirmation.getAssetId());
            String repeatedUpload = uploadWithCurl(imagePath, ticket);
            assertTrue(repeatedUpload.endsWith("HTTP_STATUS:409")
                    && repeatedUpload.contains("<Code>FileAlreadyExists</Code>"),
                    "OSS should reject overwriting the confirmed object: " + repeatedUpload);
            System.out.println("confirmed: true");
            if (storageScope == StorageScope.PUBLIC) {
                assertTrue(confirmation.getPublicUrl().startsWith(publicBaseUrl + "/"));
                System.out.println("publicUrl: " + confirmation.getPublicUrl());
            } else {
                assertNull(confirmation.getPublicUrl());
                DownloadUrlDTO download = mediaApplicationService.createDownloadUrl(ownerId, CreateDownloadUrlRequestDTO.builder().assetId(ticket.getAssetId()).build());
                assertTrue(download.getExpiresAt() > System.currentTimeMillis() / 1000);
                downloadAndCompareWithCurl(imagePath, download.getDownloadUrl());
                System.out.println("download : temporary URL verified");
            }

            if (Boolean.parseBoolean(environmentOrDefault("MEDIA_TEST_DELETE_AFTER_CONFIRM", "false"))) {
                mediaApplicationService.deleteAsset(ownerId, DeleteMediaAssetCommandDTO.builder().assetId(ticket.getAssetId()).build());
                System.out.println("cleanup  : deleted from OSS");
            }
        } finally {
            ossClient.shutdown();
        }
    }

    private OSS createOssClient(String endpoint, String region) {
        ClientBuilderConfiguration configuration = new ClientBuilderConfiguration();
        configuration.setSignatureVersion(SignVersion.V4);
        return OSSClientBuilder.create()
            .endpoint(endpoint)
            .credentialsProvider(new DefaultCredentialProvider(
                requireEnvironment("ALIYUN_OSS_ACCESS_KEY_ID"),
                requireEnvironment("ALIYUN_OSS_ACCESS_KEY_SECRET")))
            .clientConfiguration(configuration)
            .region(region)
            .build();
    }

    private MediaApplicationService createApplicationService(OSS ossClient, String endpoint,
                                                               String publicBucketName,
                                                               String privateBucketName,
                                                               String publicBaseUrl) {
        AliyunOssObjectStorageProvider storageProvider = new AliyunOssObjectStorageProvider();
        ReflectionTestUtils.setField(storageProvider, "ossClient", ossClient);
        ReflectionTestUtils.setField(storageProvider, "endpoint", endpoint);
        ReflectionTestUtils.setField(storageProvider, "publicBucketName", publicBucketName);
        ReflectionTestUtils.setField(storageProvider, "privateBucketName", privateBucketName);
        ReflectionTestUtils.setField(storageProvider, "publicBaseUrl", publicBaseUrl);
        ReflectionTestUtils.setField(storageProvider, "uploadUrlTtlSeconds", 600L);
        ReflectionTestUtils.setField(storageProvider, "downloadUrlTtlSeconds", 300L);

        MediaDomainServiceImpl domainService = new MediaDomainServiceImpl(new InMemoryMediaAssetRepository());
        return new MediaApplicationService(domainService, storageProvider);
    }

    private String uploadWithCurl(Path imagePath, UploadTicketDTO ticket)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                environmentOrDefault("CURL_EXECUTABLE", "curl.exe"),
                "--silent",
                "--show-error",
                "--connect-timeout", "15",
                "--max-time", "120",
                "--request", "PUT"));
        ticket.getRequiredHeaders().forEach((name, value) -> {
            command.add("--header");
            command.add(name + ": " + value);
        });
        command.addAll(List.of(
                "--upload-file", imagePath.toString(),
                "--write-out", "\nHTTP_STATUS:%{http_code}",
                ticket.getUploadUrl()));
        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();

        String output = readOutput(process.getInputStream());
        int exitCode = process.waitFor();
        assertEquals(0, exitCode, "curl command failed: " + output);
        return output;
    }

    private void downloadAndCompareWithCurl(Path expectedFile, String downloadUrl)
            throws IOException, InterruptedException {
        Path downloadedFile = Files.createTempFile("gbm-media-download-", ".bin");
        try {
            Process process = new ProcessBuilder(
                    environmentOrDefault("CURL_EXECUTABLE", "curl.exe"),
                    "--silent",
                    "--show-error",
                    "--connect-timeout", "15",
                    "--max-time", "120",
                    "--output", downloadedFile.toString(),
                    "--write-out", "HTTP_STATUS:%{http_code}",
                    downloadUrl)
                    .redirectErrorStream(true)
                    .start();

            String output = readOutput(process.getInputStream());
            int exitCode = process.waitFor();
            assertEquals(0, exitCode, "curl download command failed: " + output);
            assertTrue(output.endsWith("HTTP_STATUS:200"), "curl download failed: " + output);
            assertArrayEquals(Files.readAllBytes(expectedFile), Files.readAllBytes(downloadedFile));
        } finally {
            Files.deleteIfExists(downloadedFile);
        }
    }

    private String readOutput(InputStream inputStream) throws IOException {
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (output.length() > 0) {
                    output.append(System.lineSeparator());
                }
                output.append(line);
            }
        }
        return output.toString();
    }

    private String inferContentType(Path imagePath) {
        String fileName = imagePath.getFileName().toString().toLowerCase(Locale.ROOT);
        if (fileName.endsWith(".jpg") || fileName.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (fileName.endsWith(".png")) {
            return "image/png";
        }
        if (fileName.endsWith(".webp")) {
            return "image/webp";
        }
        throw new IllegalArgumentException(
                "Only jpg, jpeg, png and webp are supported; or set MEDIA_TEST_CONTENT_TYPE");
    }

    private String requireEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value.trim();
    }

    private String environmentOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? defaultValue : value.trim();
    }

    private static class InMemoryMediaAssetRepository implements MediaAssetRepository {
        private final Map<String, MediaAsset> assets = new HashMap<>();

        @Override
        public MediaAsset findById(String assetId) {
            return assets.get(assetId);
        }

        @Override
        public void save(MediaAsset asset) {
            assets.put(asset.getAssetId(), asset);
        }

        @Override
        public void update(MediaAsset asset) {
            assets.put(asset.getAssetId(), asset);
        }
    }
}
