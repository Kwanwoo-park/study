package spring.study.aws.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class S3ConfigTest {
    private final MockEnvironment settings = new MockEnvironment()
            .withProperty("cloud.aws.credentials.accessKey", "test-configured-id")
            .withProperty("cloud.aws.credentials.secretKey", "test-configured-value");
    private final AwsCredentialsProvider unavailable = () -> {
        throw SdkClientException.create("No SDK credentials");
    };

    @Test
    void usesExistingSettingsOnlyWhenTheSdkCannotResolveCredentials() {
        AwsCredentials credentials = S3Config.withConfiguredFallback(unavailable, settings).resolveCredentials();
        assertThat(credentials.accessKeyId()).isEqualTo("test-configured-id");
        assertThat(credentials.secretAccessKey()).isEqualTo("test-configured-value");

        AwsBasicCredentials sdk = AwsBasicCredentials.create("test-sdk-id", "test-sdk-value");
        assertThat(S3Config.withConfiguredFallback(() -> sdk, settings).resolveCredentials()).isSameAs(sdk);
    }

    @Test
    void rejectsIncompleteSettings() {
        settings.setProperty("cloud.aws.credentials.secretKey", " ");
        AwsCredentialsProvider credentials = S3Config.withConfiguredFallback(unavailable, settings);
        assertThatThrownBy(credentials::resolveCredentials).isInstanceOf(SdkClientException.class);
    }

    @Test
    void instanceProfileOnlyNeverUsesConfiguredKeysOrTheDefaultChain() {
        try (S3Client client = new S3Config().s3Client("ap-northeast-2", true, settings)) {
            assertThat(client.serviceClientConfiguration().credentialsProvider())
                    .isInstanceOf(InstanceProfileCredentialsProvider.class);
        }
    }
}
