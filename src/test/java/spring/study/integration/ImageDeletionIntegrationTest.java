package spring.study.integration;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import spring.study.aws.component.ImageDeletionWorker;
import spring.study.aws.entity.ImageDeletion;
import spring.study.aws.repository.ImageDeletionRepository;
import spring.study.aws.service.ImageS3Service;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Tag("infrastructure")
class ImageDeletionIntegrationTest {
    @Test
    void s3ClientRetriesAfterOutageAndPreservesTheEncodedObjectKey() throws Exception {
        CopyOnWriteArrayList<String> requests = new CopyOnWriteArrayList<>();
        HttpServer endpoint = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        endpoint.createContext("/", request -> {
            requests.add(request.getRequestMethod() + " " + request.getRequestURI().getPath());
            request.sendResponseHeaders(requests.size() == 1 ? 503 : 204, -1);
            request.close();
        });
        endpoint.start();
        S3Client s3 = S3Client.builder()
                .endpointOverride(java.net.URI.create("http://127.0.0.1:" + endpoint.getAddress().getPort()))
                .region(software.amazon.awssdk.regions.Region.US_EAST_1)
                .credentialsProvider(software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider.create())
                .overrideConfiguration(c -> c.retryStrategy(software.amazon.awssdk.retries.StandardRetryStrategy.builder()
                        .maxAttempts(1).build())).forcePathStyle(true).build();
        try {
            ImageDeletionRepository jobs = mock(ImageDeletionRepository.class);
            ImageS3Service service = new ImageS3Service(s3, jobs);
            ReflectionTestUtils.setField(service, "bucketName", "fixture");
            ImageDeletion job = new ImageDeletion(service.imageUrl("folder/봄 + 하늘.jpg"));
            ReflectionTestUtils.setField(job, "id", 11L);
            when(jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(any())).thenReturn(List.of(job));
            ImageDeletionWorker worker = new ImageDeletionWorker(jobs, service);
            worker.run();
            assertThat(job.getAttempts()).isOne();
            verify(jobs).save(job);
            verify(jobs, never()).deleteById(anyLong());
            worker.run();
            verify(jobs).deleteById(11L);
            assertThat(requests).containsExactly("DELETE /fixture/folder/봄 + 하늘.jpg", "DELETE /fixture/folder/봄 + 하늘.jpg");
        } finally {
            s3.close();
            endpoint.stop(0);
        }
    }
}
