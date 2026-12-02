package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.response.ResidentResponseDto;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * The residents that operating staff work with, kept apart from account administration.
 *
 * <p>A resident holds the {@code User} role and no operating role. An account that is also an
 * administrator, staff member or manager is left out, so the directory reveals nothing about them.
 */
@Service
@RequiredArgsConstructor
public class ResidentDirectoryService {

    private static final String RESIDENT_ROLE = "USER";
    private static final Set<String> NON_RESIDENT_ROLES = Set.of("ADMIN", "STAFF", "MANAGER");

    private final UserRepository userRepository;

    /** @return every resident, active or not, ordered by name */
    @Transactional(readOnly = true)
    public List<ResidentResponseDto> list() {
        return userRepository.findResidents(RESIDENT_ROLE, NON_RESIDENT_ROLES);
    }
}
