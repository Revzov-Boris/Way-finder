package edu.rutmiit.demo.demorest.controllers;

import edu.rutmiit.demo.demorest.assemblers.CityAssembler;
import edu.rutmiit.demo.demorest.service.CityService;
import edu.rutmiit.demo.demorest.service.IdempotentCityService;
import edu.rutmiit.demo.demorest.exception.ApiException;
import org.springframework.http.HttpStatus;
import java.security.Principal;
import java.util.UUID;
import edu.rutmiit.demo.way_finder_contract.dto.CityRequest;
import edu.rutmiit.demo.way_finder_contract.dto.CityResponse;
import edu.rutmiit.demo.way_finder_contract.dto.PatchCityRequest;
import edu.rutmiit.demo.way_finder_contract.endpoints.CityApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedResourcesAssembler;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CityController implements CityApi {
    private final CityService cityService;
    private final IdempotentCityService idempotentCities;
    private final PagedResourcesAssembler<CityResponse> pageCityAssembler;
    private final CityAssembler cityAssembler;

    @Autowired
    public CityController(CityService cityService, PagedResourcesAssembler<CityResponse> pageCityAssembler, CityAssembler cityAssembler,
                          IdempotentCityService idempotentCities) {
        this.cityService = cityService;
        this.idempotentCities = idempotentCities;
        this.pageCityAssembler = pageCityAssembler;
        this.cityAssembler = cityAssembler;
    }

    @Override
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public EntityModel<CityResponse> getCityById(Integer id) {
        return cityAssembler.toModel(cityService.findById(id));
    }

    @Override
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public PagedModel<EntityModel<CityResponse>> getAllCities(int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<CityResponse> paged = cityService.findAll(pageable);
        Page<CityResponse> springPage = new PageImpl<>(
                paged.getContent(),
                PageRequest.of(paged.getPageable().getPageNumber(), paged.getPageable().getPageSize()),
                paged.getTotalElements()
        );
        return pageCityAssembler.toModel(springPage, cityAssembler);
    }

    @Override
    @PreAuthorize("hasAnyRole('ADMIN')")
    public ResponseEntity<EntityModel<CityResponse>> createCity(CityRequest request) {
        CityResponse created = cityService.create(request);
        EntityModel<CityResponse> model = cityAssembler.toModel(created);
        return ResponseEntity
                .created(model.getRequiredLink("self").toUri())
                .body(model);
    }


    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<CityResponse> createCityIdempotent(Principal principal, String rawKey, CityRequest request) {
        if (!rawKey.matches("(?i)^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key должен быть полным UUID");
        }
        var result = idempotentCities.create(principal.getName(), UUID.fromString(rawKey), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotency-Replayed", Boolean.toString(result.replayed()))
                .body(result.city());
    }

    @Override
    @PreAuthorize("hasAnyRole('ADMIN')")
    public EntityModel<CityResponse> patchCity(PatchCityRequest request, int id) {
        return cityAssembler.toModel(cityService.patch(request, id));
    }


    @Override
    @PreAuthorize("hasAnyRole('ADMIN')")
    public EntityModel<CityResponse> deleteCity(int id) {
        return cityAssembler.toModel(cityService.delete(id));
    }
}
