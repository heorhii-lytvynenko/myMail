package com.mymail.integration.google.mappers;

import com.mymail.api.model.GoogleConnectionResponse;
import com.mymail.integration.google.entities.GoogleAccount;
import com.mymail.integration.google.service.GoogleSettings;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface GoogleAccountMapper {
    @Mapping(target = "status", source = "account")
    @Mapping(target = "scopes", source = "account")
    GoogleConnectionResponse toResponse(GoogleAccount account);

    default GoogleConnectionResponse.StatusEnum connectionStatus(GoogleAccount account) {
        return account.isReconnectRequired() || account.isRevocationPending()
                ? GoogleConnectionResponse.StatusEnum.RECONNECT_REQUIRED : GoogleConnectionResponse.StatusEnum.CONNECTED;
    }

    default List<String> scopes(GoogleAccount account) {
        return GoogleSettings.SCOPE.equals(account.getGrantedScope()) ? List.of(GoogleSettings.SCOPE) : List.of();
    }
}
