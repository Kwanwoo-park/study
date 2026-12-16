package spring.study.integration;

import com.amazonaws.ClientConfiguration;
import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.AnonymousAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder.EndpointConfiguration;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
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
        var requests = new CopyOnWriteArrayList<String>();
        var endpoint = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        endpoint.createContext("/", request -> {
            requests.add(request.getRequestMethod() + " " + request.getRequestURI().getPath());
            request.sendResponseHeaders(requests.size() == 1 ? 503 : 204, -1);
            request.close();
        });
        endpoint.start();
        var s3 = AmazonS3ClientBuilder.standard()
                .withEndpointConfiguration(new EndpointConfiguration("http://127.0.0.1:" + endpoint.getAddress().getPort(), "us-east-1"))
                .withCredentials(new AWSStaticCredentialsProvider(new AnonymousAWSCredentials()))
                .withClientConfiguration(new ClientConfiguration().withMaxErrorRetry(0))
                .withPathStyleAccessEnabled(true).build();
        try {
            var jobs = mock(ImageDeletionRepository.class);
            var service = new ImageS3Service(s3, jobs);
            ReflectionTestUtils.setField(service, "bucketName", "fixture");
            var job = new ImageDeletion(service.imageUrl("folder/봄 + 하늘.jpg"));
            ReflectionTestUtils.setField(job, "id", 11L);
            when(jobs.findFirst50ByDueAtLessThanEqualOrderByDueAtAscIdAsc(any())).thenReturn(List.of(job));
            var worker = new ImageDeletionWorker(jobs, service);
            worker.run();
            assertThat(job.getAttempts()).isOne();
            verify(jobs).save(job);
            verify(jobs, never()).deleteById(anyLong());
            worker.run();
            verify(jobs).deleteById(11L);
            assertThat(requests).containsExactly("DELETE /fixture/folder/봄 + 하늘.jpg", "DELETE /fixture/folder/봄 + 하늘.jpg");
        } finally {
            s3.shutdown();
            endpoint.stop(0);
        }
    }
}
