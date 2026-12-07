package dev.litreview.service;

import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;

final class HttpClients {
    static RestClient bounded(){
        var http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(7)).followRedirects(HttpClient.Redirect.NORMAL).build();
        var factory=new JdkClientHttpRequestFactory(http);factory.setReadTimeout(Duration.ofSeconds(18));
        return RestClient.builder().requestFactory(factory).defaultHeader("User-Agent","EvidenceLab/0.1 scholarly-research").build();
    }
}
