package com.lostnfound.api.place

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

data class Place(val id: UUID, val name: String, val building: String?)

@Repository
class PlaceRepository(private val jdbc: JdbcClient) {

    fun findAll(): List<Place> =
        jdbc.sql("SELECT id, name, building FROM places ORDER BY name")
            .query { rs, _ -> Place(rs.getObject("id", UUID::class.java), rs.getString("name"), rs.getString("building")) }
            .list()

    fun exists(id: UUID): Boolean =
        jdbc.sql("SELECT EXISTS (SELECT 1 FROM places WHERE id = :id)")
            .param("id", id)
            .query(Boolean::class.java)
            .single()
}

@RestController
@RequestMapping("/api/places")
class PlaceController(private val places: PlaceRepository) {

    /** Campus places for the "where" picker. */
    @GetMapping
    fun list(): List<Place> = places.findAll()
}
