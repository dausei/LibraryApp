package kz.kbtu.library.model

// Where a saved item stands. Saving works offline; the server learns about it when it can.
enum class FavoriteState {
    SYNCED,         // the server has it
    PENDING_ADD,    // saved here, not on the server yet (also: a guest saved it, nobody is signed in)
    PENDING_REMOVE  // removed here, the server still has it
}
