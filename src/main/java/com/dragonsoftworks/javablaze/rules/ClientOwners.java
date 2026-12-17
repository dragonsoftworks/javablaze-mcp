package com.dragonsoftworks.javablaze.rules;

import java.util.List;

/** Annotations that make an interface an outbound client: its mapped methods are no endpoints. */
final class ClientOwners {
    static final List<String> FQNS =
            List.of(
                    "org.springframework.cloud.openfeign.FeignClient",
                    "org.springframework.cloud.netflix.feign.FeignClient",
                    "org.eclipse.microprofile.rest.client.inject.RegisterRestClient");

    private ClientOwners() {}
}
