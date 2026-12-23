package org.opensourcepingpong.organization;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.opensourcepingpong.common.api.BusinessException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class OrganizationRegions {
    record Province(String name, List<String> cities) {}

    private final List<Province> provinces;
    private final Set<String> supportedRegions;

    OrganizationRegions() throws IOException {
        var data = new ClassPathResource("organization/province-cities.txt");
        try (var reader = new BufferedReader(new InputStreamReader(data.getInputStream(), StandardCharsets.UTF_8))) {
            provinces = reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#")).map(line -> {
                var fields = line.split("\\|", 2);
                return new Province(fields[0], List.of(fields[1].split("、")));
            }).toList();
        }
        supportedRegions = provinces.stream().flatMap(province -> province.cities().stream()
            .map(city -> province.name().equals(city) ? city : province.name() + " · " + city))
            .collect(Collectors.toUnmodifiableSet());
    }

    List<Province> provinces() { return provinces; }

    String requireValid(String value) {
        String region = value == null ? "" : value.strip();
        if (!supportedRegions.contains(region)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "ORG_REGION_INVALID", "请选择匹配的省份和城市");
        }
        return region;
    }
}
