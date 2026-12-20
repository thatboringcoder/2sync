CXXFLAGS ?= -O2 -Wall -Wextra
RCC ?= $(shell pkg-config --variable=libexecdir Qt6Core)/rcc
2sync-kde: desktop.cpp brand.cpp
	$(CXX) -std=c++17 -fPIC $(CXXFLAGS) $^ -o $@ $(shell pkg-config --cflags --libs Qt6Widgets)
brand.cpp: brand.qrc miralier.png wordmark.png
	$(RCC) -name brand $< -o $@
check: 2sync-kde
	python3 -B -m unittest -v
	QT_QPA_PLATFORM=offscreen ./2sync-kde
install: 2sync-kde
	python3 -B install.py
.PHONY: check install
