package com.example.maxx.Screens.Roomdatabase

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "proxy_profiles")
data class ProxyProfile(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val ip: String,
    val port: Int,
    val protocol: String,
    val username: String? = null,
    val password: String? = null,
    val isFavorite: Boolean = false,
    val bandwidthLimitMB: Int? = null,
    val orderIndex: Int = 0,
    val remarks: String? = null,
    val country: String? = null,
    val city: String? = null,
    val flagUrl: String? = null,
    val isp: String? = null
)

data class GeoIPResponse(
    val country: String?,
    val countryCode: String?,
    val city: String?,
    val isp: String?
)

@Dao
interface ProxyDao {

    @Query("SELECT * FROM proxy_profiles ORDER BY isFavorite DESC, orderIndex ASC")
    fun getAll(): Flow<List<ProxyProfile>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: ProxyProfile)

    @Update
    suspend fun update(profile: ProxyProfile)

    @Delete
    suspend fun delete(profile: ProxyProfile)

    @Query("DELETE FROM proxy_profiles WHERE id IN (:ids)")
    suspend fun deleteMultiple(ids: List<Int>)

    @Query("UPDATE proxy_profiles SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavoriteStatus(id: Int, isFavorite: Boolean)
}

@Database(entities = [ProxyProfile::class], version = 2)
abstract class ProxyDatabase : RoomDatabase() {
    abstract fun proxyDao(): ProxyDao
}


