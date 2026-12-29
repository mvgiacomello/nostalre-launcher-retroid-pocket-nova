// Unit tests of the bridge (bridge/grf_server.cpp, mixcrypt.h): GRF reading, decryption, names and the origin rule.
// The server is one file whose helpers are its own, so the tests include it whole, its main() under another name.
// tests/component/test_bridge.py checks the same program from outside, over HTTP.
#define main grf_server_main
#include "grf_server.cpp"
#undef main

namespace {

int failures = 0;

#define CHECK( condition ) \
	do{ \
		if( !( condition ) ){ \
			fprintf( stderr, "FAIL  %s:%d: %s\n", __FILE__, __LINE__, #condition ); \
			++failures; \
		} \
	}while( false )

std::string scratch; // a folder of this run's own

std::string bytes_le( uint64_t v, int size ){
	std::string out;
	for( int i = 0; i < size; i++, v >>= 8 )
		out += (char)( v & 0xFF );
	return out;
}

std::string deflated( const std::string& data ){
	uLongf len = compressBound( (uLong)data.size() );
	std::string out( len, '\0' );
	compress( (Bytef*)out.data(), &len, (const Bytef*)data.data(), (uLong)data.size() );
	out.resize( len );
	return out;
}

void shuffle( unsigned char* p ){
	unsigned char o[8] = { p[3], p[4], p[5], p[0], p[1], p[6], p[2], p[7] };
	memcpy( p, o, 8 );
	// the last byte's swaps are their own inverse: take them from the code under test
	unsigned char last[8] = { 0, 0, 0, 0, 0, 0, 0, p[7] };
	mixcrypt::unshuffle( last );
	p[7] = last[7];
}

/// decrypt_file's inverse: the block cipher is its own (one round, no key)
void encrypt_file( uint8_t flags, uint32_t compressed_len, std::string& data ){
	size_t digits = std::to_string( compressed_len ).size();
	size_t cycle = digits < 3 ? 3 : digits < 5 ? digits + 1 : digits < 7 ? digits + 9 : digits + 15;
	size_t plain = 0;
	for( size_t i = 0; ( i + 1 ) * 8 <= data.size(); i++ ){
		unsigned char* p = (unsigned char*)data.data() + i * 8;
		if( i < 20 || ( ( flags & mixcrypt::FLAG_MIXED ) && i % cycle == 0 ) ){
			mixcrypt::decrypt( p );
		}else if( flags & mixcrypt::FLAG_MIXED ){
			if( plain == 7 ){
				shuffle( p );
				plain = 0;
			}
			plain++;
		}
	}
}

struct File{
	std::string name, data;
	uint8_t encryption;
};

/// A GRF of either format holding [files], written to the scratch folder.
std::string write_grf( const std::string& name, const std::vector<File>& files, bool v3 ){
	std::string body, table;
	for( const File& f : files ){
		std::string packed = deflated( f.data );
		uint32_t len = (uint32_t)packed.size();
		packed.resize( ( packed.size() + 7 ) / 8 * 8 );
		if( f.encryption )
			encrypt_file( f.encryption, len, packed );
		table += f.name + '\0' + bytes_le( len, 4 ) + bytes_le( packed.size(), 4 ) + bytes_le( f.data.size(), 4 )
			+ (char)( GRF_FLAG_FILE | f.encryption ) + bytes_le( body.size(), v3 ? 8 : 4 );
		body += packed;
	}
	std::string packed_table = deflated( table );
	std::string head = v3 ? std::string( "Event Horizon\0\0", 15 ) : std::string( "Master of Magic" );
	head.resize( 30 );
	head += bytes_le( body.size(), v3 ? 8 : 4 );
	head.resize( 42 );
	head += bytes_le( v3 ? 0x300 : 0x200, 4 );

	std::string path = scratch + "/" + name;
	std::ofstream( path, std::ios::binary ) << head << body << ( v3 ? std::string( 4, '\0' ) : "" )
		<< bytes_le( packed_table.size(), 4 ) << bytes_le( table.size(), 4 ) << packed_table;
	return path;
}

std::string entry( const std::string& path ){
	std::string out;
	auto it = entries.find( path );
	return it != entries.end() && read_entry( it->second, out ) ? out : "(unreadable)";
}

void decryption(){
	// the vector nostalRE's own test has (client/lib/formats/src/mixcrypt.rs)
	CHECK( mixcrypt::decrypt_block( UINT64_MAX - 123456789 ) == 12316197016309868543ULL );
	for( uint64_t v : std::initializer_list<uint64_t>{ 0, 1, 0x0123456789ABCDEF, UINT64_MAX } )
		CHECK( mixcrypt::decrypt_block( mixcrypt::decrypt_block( v ) ) == v );

	std::string untouched( 400, 'x' ), data = untouched;
	mixcrypt::decrypt_file( GRF_FLAG_FILE, 400, data );
	CHECK( data == untouched ); // not flagged as encrypted

	for( uint8_t flags : { mixcrypt::FLAG_HEADER, mixcrypt::FLAG_MIXED } )
		// each length has its own cycle of encrypted blocks
		for( size_t size : { 7, 8, 96, 1000, 5000, 200000 } ){
			std::string plain;
			for( size_t i = 0; i < size; i++ )
				plain += (char)( i * 31 >> 3 );
			std::string round = plain;
			encrypt_file( flags, (uint32_t)size, round );
			CHECK( size < 8 || round != plain );
			mixcrypt::decrypt_file( flags, (uint32_t)size, round );
			CHECK( round == plain );
		}
}

void archives(){
	// incompressible, so the packed data is long enough for every kind of block
	std::string noise;
	for( uint32_t i = 0, x = 1; i < 4000; i++, x = x * 1664525u + 1013904223u )
		noise += (char)( x >> 24 );

	CHECK( load_grf( write_grf( "first.grf", {
		{ "data\\Shared.txt", "from the first", 0 },
		{ "data\\mixed.bin", noise, mixcrypt::FLAG_MIXED },
		{ "data\\header.bin", noise, mixcrypt::FLAG_HEADER },
	}, false ) ) );
	CHECK( load_grf( write_grf( "second.grf", {
		{ "data\\shared.txt", "from the second", 0 },
		{ "data\\only-second.txt", "0x300", 0 },
	}, true ) ) );
	CHECK( entry( "data/shared.txt" ) == "from the first" ); // case and separators aside, the first archive wins
	CHECK( entry( "data/only-second.txt" ) == "0x300" );
	CHECK( entry( "data/mixed.bin" ) == noise );
	CHECK( entry( "data/header.bin" ) == noise );

	std::ofstream( scratch + "/bad.grf" ) << std::string( 100, 'x' );
	CHECK( !load_grf( scratch + "/bad.grf" ) );
	CHECK( !load_grf( scratch + "/missing.grf" ) );
}

void names_and_paths(){
	CHECK( normalize( "Data\\Texture/A.BMP" ) == "data/texture/a.bmp" );
	// "유" is C0 AF in CP949: "À¯" as Latin-1 characters, percent-encoded as UTF-8 by the hub
	CHECK( decode_path( "data/%C3%80%C2%AF.bmp" ) == "data/\xC0\xAF.bmp" );
	CHECK( decode_path( "100%" ) == "100%" );
	CHECK( content_type( "a/B.MP3" ) == "audio/mpeg" );
	CHECK( content_type( "noextension" ) == "application/octet-stream" );

	std::ofstream( scratch + "/DATA.INI" ) << "[Data]\r\n2=second.grf\r\n10=tenth.grf\r\n1=first.grf \r\n";
	CHECK( ( data_ini( scratch ) == std::vector<std::string>{ "first.grf", "second.grf", "tenth.grf" } ) );
}

void origins(){
	CHECK( origin_allowed( "" ) ); // not a browser
	CHECK( origin_allowed( "http://localhost:8080" ) );
	CHECK( origin_allowed( "http://127.0.0.1" ) );
	CHECK( !origin_allowed( "https://example.com" ) );
	CHECK( !origin_allowed( "http://localhost.example.com" ) );
	CHECK( !origin_allowed( "null" ) );
}

}

int main(){
	scratch = ( std::filesystem::temp_directory_path() / ( "bridge-tests-" + std::to_string( getpid() ) ) ).string();
	std::filesystem::create_directories( scratch );
	decryption();
	archives();
	names_and_paths();
	origins();
	std::filesystem::remove_all( scratch );
	if( failures == 0 )
		printf( "bridge: ok\n" );
	return failures == 0 ? 0 : 1;
}
