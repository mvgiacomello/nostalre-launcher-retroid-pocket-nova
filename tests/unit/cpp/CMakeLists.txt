cmake_minimum_required( VERSION 3.13 )
project( bridge-tests CXX )

set( CMAKE_CXX_STANDARD 17 )
set( CMAKE_CXX_STANDARD_REQUIRED ON )

find_package( Threads REQUIRED )
find_package( ZLIB REQUIRED )

add_executable( bridge-tests bridge_test.cpp )
target_include_directories( bridge-tests PRIVATE ../../../bridge )
target_link_libraries( bridge-tests Threads::Threads ZLIB::ZLIB )

enable_testing()
add_test( NAME bridge COMMAND bridge-tests )
