CXXFLAGS ?= -O2 -Wall -Wextra
2sync-kde: desktop.cpp
	$(CXX) -std=c++17 -fPIC $(CXXFLAGS) $< -o $@ $(shell pkg-config --cflags --libs Qt6Widgets)
check: 2sync-kde
	python3 -B -m unittest -v
	QT_QPA_PLATFORM=offscreen ./2sync-kde
install: 2sync-kde
	python3 -B install.py
.PHONY: check install
