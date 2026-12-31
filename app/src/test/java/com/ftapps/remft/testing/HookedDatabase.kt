package com.ftapps.remft.testing

import com.ftapps.remft.data.db.DatabaseHolder
import com.ftapps.remft.data.db.DatabaseSource
import com.ftapps.remft.data.db.RemftDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

class HookedDatabase(private val holder: DatabaseHolder, private val before: () -> Unit) : DatabaseSource {
    override fun invoke(): RemftDatabase {
        before()
        return holder.db
    }

    override fun <T> watch(query: (RemftDatabase) -> Flow<T>): Flow<T> = flow {
        before()
        emitAll(holder.watch(query))
    }
}
