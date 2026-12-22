package com.app.modules.user.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import com.app.modules.user.entity.Role;
import java.util.Optional;

@Repository
public interface RoleRepo extends JpaRepository<Role, Long> {

    @Query(value = "SELECT * FROM roles WHERE role_name = ?1 LIMIT 1", nativeQuery = true)
    Optional<Role> findByRoleName(String roleName);
}