package kz.kbtu.library.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

// Our own backend (the Node.js server in /backend). Retrofit turns every function into an HTTP call.
// Functions return Response<T> instead of T so that error answers (409 "item already borrowed")
// can be read like normal answers instead of being thrown as exceptions.
interface LibraryApi {

    // ---- Accounts ----
    @POST("api/auth/register") suspend fun register(@Body body: RegisterRequest): Response<AuthResponseDto>
    @POST("api/auth/login") suspend fun login(@Body body: LoginRequest): Response<AuthResponseDto>
    @POST("api/auth/logout") suspend fun logout(): Response<Unit>
    @GET("api/me") suspend fun me(): Response<ProfileDto>
    @PATCH("api/me") suspend fun rename(@Body body: RenameRequest): Response<ProfileDto>

    // ---- The library. etag = the value of the previous answer; 304 means "nothing changed" ----
    @GET("api/library") suspend fun library(@Header("If-None-Match") etag: String?): Response<LibraryDto>

    @POST("api/items") suspend fun addItem(@Body body: ItemRequest): Response<ItemDto>
    @PUT("api/items/{id}") suspend fun updateItem(@Path("id") id: Int, @Body body: ItemRequest): Response<ItemDto>
    @DELETE("api/items/{id}") suspend fun deleteItem(@Path("id") id: Int): Response<Unit>
    @POST("api/items/{id}/return") suspend fun returnItem(@Path("id") itemId: Int): Response<ReturnResponseDto>

    @POST("api/members") suspend fun addMember(@Body body: MemberRequest): Response<MemberDto>
    @PUT("api/members/{id}") suspend fun renameMember(@Path("id") id: Int, @Body body: MemberRequest): Response<MemberDto>
    @DELETE("api/members/{id}") suspend fun deleteMember(@Path("id") id: Int): Response<Unit>
    @POST("api/members/{id}/pay-fines") suspend fun payFines(@Path("id") id: Int): Response<PaidDto>

    @POST("api/loans") suspend fun borrow(@Body body: BorrowRequest): Response<LoanDto>
    @POST("api/loans/{id}/renew") suspend fun renew(@Path("id") loanId: Int): Response<LoanDto>
    @POST("api/reservations") suspend fun reserve(@Body body: ReserveRequest): Response<PositionDto>
    @DELETE("api/reservations/{id}") suspend fun cancelReservation(@Path("id") id: Int): Response<Unit>

    // ---- Saved items of the account ----
    @GET("api/me/favorites") suspend fun favorites(): Response<FavoritesDto>
    @PUT("api/me/favorites/{id}") suspend fun addFavorite(@Path("id") itemId: Int): Response<Unit>
    @DELETE("api/me/favorites/{id}") suspend fun removeFavorite(@Path("id") itemId: Int): Response<Unit>
}
