package com.example.DormlyBackend.repository;

import com.example.DormlyBackend.dto.response.ResidentResponseDto;
import com.example.DormlyBackend.entity.authentication.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {
    @Query("""
            SELECT u
            FROM User u
            LEFT JOIN FETCH u.roles
            WHERE u.id = :id
            """)
    Optional<User> findUserWithRoles(UUID id);

    @Query("""
                SELECT u
                FROM User u
                LEFT JOIN FETCH u.roles
                WHERE u.email = :email
            """)
    Optional<User> findUserWithRolesByEmail(@Param("email") String email);

    Optional<User> findByEmail(String username);


    @Query("""
    SELECT DISTINCT u FROM User u
    LEFT JOIN FETCH u.roles r
    LEFT JOIN FETCH r.permissions
    WHERE u.email = :email
      AND u.isActive = true
    """)
    Optional<User> findByEmailWithRolesAndPermissions(@Param("email") String email);

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN u.roles r
            WHERE UPPER(r.name) IN :roleNames
            """)
    java.util.List<User> findByRoleNameIn(@Param("roleNames") java.util.Set<String> roleNames);

    /**
     * Finds the account a notification recipient string points at.
     *
     * @param address an account email (matched with the database's case rules) or an account id;
     *                phone numbers and device tokens do not identify an account
     * @return the account, or empty when the address is null, blank or matches none
     */
    default Optional<User> findByRecipientAddress(String address) {
        if (address == null || address.isBlank()) {
            return Optional.empty();
        }
        return findByEmail(address).or(() -> {
            try {
                return findById(UUID.fromString(address));
            } catch (IllegalArgumentException notAnId) {
                return Optional.empty();
            }
        });
    }

    /**
     * Lists the resident directory: every account that holds {@code residentRole} and none of
     * {@code excludedRoles}, active or not, ordered by name then id.
     *
     * @param residentRole  upper-case role name that makes an account a resident
     * @param excludedRoles upper-case role names that keep an account out of the directory
     * @return one entry per account; {@code studentCode} is null when there is no student profile
     */
    @Query("""
            SELECT new com.example.DormlyBackend.dto.response.ResidentResponseDto(
                u.id, u.fullName, u.email, u.phoneNumber, u.DateOfBirth, p.studentCode,
                u.isActive, u.audit.createdAt)
            FROM User u
            LEFT JOIN StudentProfile p ON p.user = u
            WHERE EXISTS (SELECT 1 FROM u.roles held WHERE UPPER(held.name) = :residentRole)
              AND NOT EXISTS (SELECT 1 FROM u.roles other WHERE UPPER(other.name) IN :excludedRoles)
            ORDER BY u.fullName, u.id
            """)
    List<ResidentResponseDto> findResidents(
            @Param("residentRole") String residentRole,
            @Param("excludedRoles") Set<String> excludedRoles);
}
