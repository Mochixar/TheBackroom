cmake_minimum_required(VERSION 3.22.1)
project("thebackroom")

# Find the Oboe package from the Gradle dependency
find_package(oboe REQUIRED CONFIG)

# Create the main library
add_library(thebackroom SHARED native-lib.cpp)

# Link the libraries
target_link_libraries(thebackroom
        oboe::oboe
        log
        android
)