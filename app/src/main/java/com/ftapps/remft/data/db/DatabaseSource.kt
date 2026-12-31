package com.ftapps.remft.data.db

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

interface DatabaseSource : () -> RemftDatabase {
    fun <T> watch(query: (RemftDatabase) -> Flow<T>): Flow<T>
}

suspend fun <T> DatabaseSource.read(query: suspend (RemftDatabase) -> T): T =
    watch { database -> flow { emit(query(database)) } }.first()
