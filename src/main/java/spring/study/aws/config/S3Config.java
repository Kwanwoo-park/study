package spring.study.aws.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProviderChain;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
@Slf4j
public class S3Config {
    @Bean(destroyMethod = "close")
    public S3Client s3Client(@Value("${cloud.aws.region.static}") String region,
                             @Value("${study.s3.instance-profile-only:${STUDY_S3_INSTANCE_PROFILE_ONLY:false}}") boolean instanceProfileOnly,
                             Environment environment) {
        AwsCredentialsProvider credentials = instanceProfileOnly
                ? InstanceProfileCredentialsProvider.create()
                : withConfiguredFallback(DefaultCredentialsProvider.builder().build(), environment);
        return S3Client.builder().region(Region.of(region)).credentialsProvider(credentials).build();
    }

    static AwsCredentialsProvider withConfiguredFallback(AwsCredentialsProvider sdk, Environment environment) {
        // Resolve the pre-migration settings only if the SDK cannot find credentials.
        // An S3 permission error must never trigger a retry under another identity.
        AwsCredentialsProvider configured = () -> {
            String accessKey = environment.getProperty("cloud.aws.credentials.accessKey");
            String secretKey = environment.getProperty("cloud.aws.credentials.secretKey");
            if (!StringUtils.hasText(accessKey) || !StringUtils.hasText(secretKey)) {
                log.error("S3 인증 실패. AWS 기본 자격 증명을 찾지 못했고 외부 설정의 키 쌍도 누락됐습니다.");
                throw SdkClientException.create("No complete S3 credential pair configured");
            }
            return AwsBasicCredentials.create(accessKey.strip(), secretKey.strip());
        };
        // Reuse the successful provider instead of retrying IMDS for each photo in a post.
        return AwsCredentialsProviderChain.of(sdk, configured);
    }
}
