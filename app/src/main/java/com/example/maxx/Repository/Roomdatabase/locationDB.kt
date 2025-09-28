//package com.example.maxx.Screens.Roomdatabase
//
//import android.content.Context
//import androidx.compose.runtime.getValue
//import androidx.compose.runtime.mutableStateMapOf
//import androidx.compose.runtime.mutableStateOf
//import androidx.compose.runtime.setValue
//import androidx.lifecycle.ViewModel
//import androidx.lifecycle.viewModelScope
//import androidx.room.Dao
//import androidx.room.Database
//import androidx.room.Delete
//import androidx.room.Entity
//import androidx.room.Insert
//import androidx.room.OnConflictStrategy
//import androidx.room.PrimaryKey
//import androidx.room.Query
//import androidx.room.Room
//import androidx.room.RoomDatabase
//import dagger.hilt.android.lifecycle.HiltViewModel
//import kotlinx.coroutines.flow.Flow
//import kotlinx.coroutines.flow.SharingStarted
//import kotlinx.coroutines.flow.map
//import kotlinx.coroutines.flow.stateIn
//import kotlinx.coroutines.launch
//import javax.inject.Inject
//import dagger.Module
//import dagger.Provides
//import dagger.hilt.InstallIn
//import dagger.hilt.components.SingletonComponent
//import dagger.hilt.android.qualifiers.ApplicationContext
//import javax.inject.Singleton
//
//
//@Entity(tableName = "locations")
//data class LocationEntity(
//    @PrimaryKey val name: String,
//    val subtitle: String,
//    val flag: String
//)
//
//@Entity(tableName = "favorites")
//data class FavoriteEntity(
//    @PrimaryKey val name: String
//)
//
//@Dao
//interface LocationDao {
//
//    @Query("SELECT * FROM locations")
//    suspend fun getAllLocations(): List<LocationEntity>
//
//    @Insert(onConflict = OnConflictStrategy.REPLACE)
//    suspend fun insertAll(locations: List<LocationEntity>)
//
//    @Query("SELECT * FROM favorites")
//    fun getFavorites(): Flow<List<FavoriteEntity>>
//
//    @Insert(onConflict = OnConflictStrategy.REPLACE)
//    suspend fun addFavorite(fav: FavoriteEntity)
//
//    @Delete
//    suspend fun removeFavorite(fav: FavoriteEntity)
//}
//
//class LocationRepository(private val dao: LocationDao) {
//
//    val favorites: Flow<List<String>> = dao.getFavorites().map { it.map { fav -> fav.name } }
//
//    suspend fun getAllLocations(): List<LocationEntity> = dao.getAllLocations()
//
//    suspend fun addFavorite(name: String) = dao.addFavorite(FavoriteEntity(name))
//    suspend fun removeFavorite(name: String) = dao.removeFavorite(FavoriteEntity(name))
//}
//
//
//@HiltViewModel
//class LocationViewModel @Inject constructor(
//    private val repo: LocationRepository
//) : ViewModel() {
//
//    var allLocations by mutableStateOf<List<LocationEntity>>(emptyList())
//        private set
//
//    val favorites = repo.favorites.stateIn(
//        viewModelScope,
//        SharingStarted.WhileSubscribed(5000),
//        emptyList()
//    )
//
//    val selected = mutableStateMapOf<String, Boolean>()
//
//    init {
//        viewModelScope.launch {
//            allLocations = repo.getAllLocations()
//            allLocations.forEach {
//                selected[it.name] = false
//            }
//        }
//    }
//
//    fun toggleFavorite(name: String) {
//        viewModelScope.launch {
//            if (favorites.value.contains(name)) repo.removeFavorite(name)
//            else repo.addFavorite(name)
//        }
//    }
//
//    fun toggleSelect(name: String) {
//        selected[name] = !(selected[name] ?: false)
//    }
//
//    fun setAllSelected(isChecked: Boolean) {
//        allLocations.forEach { selected[it.name] = isChecked }
//    }
//}
//
//@Database(
//    entities = [LocationEntity::class, FavoriteEntity::class],
//    version = 1,
//    exportSchema = false
//)
//abstract class RoomDB : RoomDatabase() {
//
//    abstract fun locationDao(): LocationDao
//
//    companion object {
//        @Volatile
//        private var INSTANCE: RoomDB? = null
//
//        fun getDatabase(context: Context): RoomDB {
//            return INSTANCE ?: synchronized(this) {
//                val instance = Room.databaseBuilder(
//                    context.applicationContext,
//                    RoomDB::class.java,
//                    "locations_db"
//                ).fallbackToDestructiveMigration().build()
//                INSTANCE = instance
//                instance
//            }
//        }
//    }
//}
//
//
//@Module
//@InstallIn(SingletonComponent::class)
//object RoomModule {
//
//    @Provides
//    @Singleton
//    fun provideDatabase(@ApplicationContext context: Context): RoomDB {
//        return Room.databaseBuilder(
//            context,
//            RoomDB::class.java,
//            "locations_db"
//        ).fallbackToDestructiveMigration().build()
//    }
//
//    @Provides
//    fun provideLocationDao(db: RoomDB): LocationDao = db.locationDao()
//
//    @Provides
//    fun provideRepository(dao: LocationDao): LocationRepository = LocationRepository(dao)
//}
