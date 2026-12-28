/*

SIMMODEL.CPP - Simulator model manager

Revision History:

10/25/96	MR	Objectized from SIMOBJ.C

*/

/* Standard C includes */

#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <math.h>

/* Global variable set */

#include "global.h"
#include "simmodel.h"
#include "model.h"
#include "3d.h"
#include "texture.h"
#include "main.h"
#include "smodel.h"
#include "simobj.h"
#include "editor.h"
#include "special.h"
#include "engine.h"
#include "level.h"

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	gameLoopFlag;
extern int	gMakeDCFiles;
extern int	gBlackAndWhiteFlag;

/////////////////////////////////////////////////////////////////////////////
//
// CModelManager class
//
/////////////////////////////////////////////////////////////////////////////

/*

	CModelManager - Constructor, reset important variables

*/

CModelManager::CModelManager() {

	// Reset sceneryModelPtr

	sceneryModelPtr = 0;

	// Reset arrays

	memset(sceneryModelNameList,0,sizeof(sceneryModelNameList));
	memset(sceneryModelList,0,sizeof(sceneryModelList));

}

/*

	~CModelManager - Destructor, clean house

*/

CModelManager::~CModelManager() {
	reset();
}

/*

	reset - Clear out all models

*/

void	CModelManager::reset() {
	int	i;

	// Go through list, and free up model if its allocated

	for (i = 0; i < MAX_SCENERY_MODEL; i++) {
		if (sceneryModelList[i] != 0) {
			sceneryModelNameList[i][0] = 0;
//			freeModel(sceneryModelList[i]);
			delete sceneryModelList[i];
			sceneryModelList[i] = 0;
		}
	}

	// Reset sceneryModelPtr!!

	sceneryModelPtr = 0;

	//!KLUDGE! If this is the scenery model manager, delete dangling
	//	   pointers

	if (this == gSceneryManager) {
		for (i = 0; i < MAX_BOXES; i++) {
			gSit->boxList[i].model = 0;
		}
	}

}

/*

	getSceneryModel - Return a pointer to MRGL structure for a given scenery

*/

C3DModel	*CModelManager::getModel(const char *name) {
	int	i;

	//!TEST! If in game loop then bail

	if (gameLoopFlag && !gEditor->on()) {
		GTFO("CModelManager::getModel - Don't call me in real time, please!");
	}

	// Find the model in the list

	//!SPEED! This is a linear search

	for (i = 0; i < sceneryModelPtr; i++) {
		if (stricmp(name,sceneryModelNameList[i]) == 0) {
			// Check if model has been loaded
			if (sceneryModelList[i] == 0) {
				sceneryModelList[i] = new C3DModel;
				if (sceneryModelList[i] == 0) GTFO("CModelManager::getModel - Out of memory");
				sceneryModelList[i]->load(name);
			}
			return(sceneryModelList[i]);
		}
	}

	// If we got this far, we must load the model

	i = sceneryModelPtr;

	sceneryModelPtr++;
	if (sceneryModelPtr >= MAX_SCENERY_MODEL) {
		GTFO("CModelManager::getModel - We have wrapped on : %s",name);
		sceneryModelPtr = 0;
	}

	// Check if a scenery has been loaded in current slot

	if (sceneryModelList[i] != 0) {

		// Free up memory from model in this slot

//		freeModel(sceneryModelList[i]);
		delete sceneryModelList[i];
		sceneryModelList[i] = 0;

	}

	// Load the scenery model, and save off its name

	sceneryModelList[i] = new C3DModel;
	if (sceneryModelList[i] == 0) GTFO("CModelManager::getModel - Out of memory");
	sceneryModelList[i]->load(name);
//	unlightModel(sceneryModelList[i]);
	strcpy(sceneryModelNameList[i],name);

	// Return the pointer to the model

	return(sceneryModelList[i]);

}

/*

	loadAllTextures - Load all textures for our models

*/

#define _TWIDDLEADR(COORD)      ((COORD & 1)             | ((COORD >> 1) & 1) << 2   |  \
                                ((COORD >> 2) & 1) << 4  | ((COORD >> 3) & 1) << 6   |  \
                                ((COORD >> 4) & 1) << 8  | ((COORD >> 5) & 1) << 10  |  \
                                ((COORD >> 6) & 1) << 12 | ((COORD >> 7) & 1) << 14  |  \
                                ((COORD >> 8) & 1) << 16 | ((COORD >> 9) & 1) << 18)

#define TwiddledOffset(X, Y)    ((_TWIDDLEADR(X) << 1) | _TWIDDLEADR(Y))

static int	textureSize[MAX_SCENERY_MODEL];
static int	opacityFlag[MAX_SCENERY_MODEL];
static char	modelNameList[MAX_SCENERY_MODEL][16];

void	CModelManager::loadAllTextures() {
	int	i;

	// Index and sort them

	indexAndSort();

	// Create scenery .DC2 file

	char	dc2[256];
	char	dc3[256];
	mergeFilename(dc2,0,0,gSit->levelBaseName,".DC2");
	mergeFilename(dc3,0,0,gSit->levelBaseName,".DC3");

#ifndef WINCE

	// Load all scenery textures

	for (i = 0; i < sceneryModelPtr; i++) {
		sceneryModelList[index[i]]->cache();
	}

	// Make sure we have the right instance

	if (this != gSceneryManager) {
		return;
	}

	// Make .DC2 and .DC3 file

	if (gMakeDCFiles) {

		FILE	*f;
		f = dopen("",dc2,"wb");
		memset(modelNameList,0,sizeof(modelNameList));
		for (i = 0; i < sceneryModelPtr; i++) {
			textureStruct *t = sceneryModelList[i]->getTexture();
			g3D->texture(t);
			textureSize[i] = textureSizeFlag;
			opacityFlag[i] = opacity_base != 0;
			strcpy(modelNameList[i],sceneryModelNameList[i]);
		}
		fwrite(&sceneryModelPtr,4,1,f);
		fwrite(textureSize,sceneryModelPtr,4,f);
		fwrite(opacityFlag,sceneryModelPtr,4,f);
		fwrite(modelNameList,sizeof(modelNameList),1,f);
		fclose(f);

		f = dopen("",dc3,"wb");
		int	APIsave = APImode;
		APImode = 0;
		unsigned short *buffer = (unsigned short*)malloc(256 * 256 * 2);
		if (buffer == 0) GTFO("Can't write smoke.dc");
		for (i = 0; i < sceneryModelPtr; i++) {
			textureStruct *t = sceneryModelList[i]->getTexture();
			g3D->texture(t);
			int	x,y;
			for (y = 0; y < textureSizeFlag; y += 2) {
				unsigned char *s = texture_base + y * textureSizeFlag;
				unsigned char *o = opacity_base + y * textureSizeFlag;
				for (x = 0; x < textureSizeFlag; x += 2) {
					unsigned short *d = buffer + TwiddledOffset(x / 2,y / 2);
					unsigned int	p1,p2,p3,p4;
					if (opacity_base) {
						p1 = textureTable32[s[0]] | ((unsigned int)o[0] << 24);
						p2 = textureTable32[s[1]] | ((unsigned int)o[1] << 24);
						p3 = textureTable32[s[textureSizeFlag]] | ((unsigned int)o[textureSizeFlag] << 24);
						p4 = textureTable32[s[textureSizeFlag + 1]] | ((unsigned int)o[textureSizeFlag + 1] << 24);
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						p2 = ((p3 & 0xfefefefe) >> 1) + ((p4 & 0xfefefefe) >> 1);
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						unsigned int	r,g,b,a;
						a = p1 >> 28;
						r = (p1 & 0xff0000) >> 20;
						g = (p1 & 0xff00) >> 12;
						b = (p1 & 0xff) >> 4;
						*d = (a << 12) | (r << 8) | (g << 4) | b;
					} else {
						p1 = textureTable32[s[0]];
						p2 = textureTable32[s[1]];
						p3 = textureTable32[s[textureSizeFlag]];
						p4 = textureTable32[s[textureSizeFlag + 1]];
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						p2 = ((p3 & 0xfefefefe) >> 1) + ((p4 & 0xfefefefe) >> 1);
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						unsigned int	r,g,b,a;
						r = (p1 & 0xff0000) >> 19;
						g = (p1 & 0xff00) >> 10;
						b = (p1 & 0xff) >> 3;
						*d = (r << 11) | (g << 5) | b;
					}
					s += 2;
					o += 2;
				}
			}
			fwrite(buffer,textureSizeFlag * textureSizeFlag / 2,1,f);
		}
		fclose(f);
		free(buffer);
		APImode = APIsave;

	}

#else

	// Make sure we have the right instance

	if (this == gSceneryManager) {
		CInStreamFile	f;
		if (f.open("",dc2)) {
			int	numObj;
			f.read(&numObj,4);
			f.read(textureSize,sceneryModelPtr * 4);
			f.read(opacityFlag,sceneryModelPtr * 4);
			f.read(modelNameList,sizeof(modelNameList));
			f.close();
			if (!f.open("",dc3)) {
				GTFO("Can't find DC3 file");
			}
			// Run through each saved texture to find the object
			// to attach to
			for (i = 0; i < numObj; i++) {
				int	j;
				for (j = 0; j < sceneryModelPtr; j++) {
					if (stricmp(sceneryModelNameList[j],modelNameList[i]) == 0) {
						break;
					}
				}
				// Make sure we have object to attach to
				if (j == sceneryModelPtr) continue;
				// Grab the texture
				textureStruct *t = sceneryModelList[j]->getTexture();
				int	size,opacity;
				size = textureSize[i];
				opacity = opacityFlag[i];
				if (opacity) {
					g3D->memoryTexture(t,size,0);
				} else {
					g3D->memoryTexture(t,size,0,0,0);
				}
				APIlockTexture(t);
				f.read(rowTable[0],size * size / 2);
				if (gBlackAndWhiteFlag) {
					int	x,y;
					for (y = 0; y < size / 2; y++) {
						unsigned short *d = (unsigned short*)rowTable[y];
						for (x = 0; x < size / 2; x++) {
							unsigned short	c = *d;
							unsigned int	r,g,b;
							if (!opacity) {
								unsigned int	r,g,b;
								r = (c >> 11) << 3;
								g = ((c >> 5) << 2) & 0xff;
								b = (c << 3) & 0xff;
								unsigned int	v;
								v = r * 0.30F + g * 0.59F + b * 0.11F;
								*d = (v >> 3) | ((v >> 2) << 5) | ((v >> 3) << 11);
							} else {
								r = (c >> 8) & 0xf;
								g = (c >> 4) & 0xf;
								b = c & 0xf;
								unsigned int	v;
								v = r * 0.30F + g * 0.59F + b * 0.11F;
								*d = (c & 0xf000) | (v << 8) | (v << 4) | v;
							}
							d++;
						}
					}
				}
				APIunlockTexture();
			}
			f.close();
		}
	}

	// Make sure models have their shortcut pointers working

	for (i = 0; i < sceneryModelPtr; i++) {
		sceneryModelList[index[i]]->cache();
	}

#endif



}

/*

	CModelManager::preCache - Precache name of model

*/

void	CModelManager::preCache(const char *name) {
	int	i;

	// Search for name

	for (i = 0; i < sceneryModelPtr; i++) {
		if (stricmp(name,sceneryModelNameList[i]) == 0) {
			return;
		}
	}

	// Get next slot

	i = sceneryModelPtr;

	sceneryModelPtr++;
	if (sceneryModelPtr >= MAX_SCENERY_MODEL) {
		GTFO("CModelManager::getModel - We have wrapped on : %s",name);
		sceneryModelPtr = 0;
	}

	// Copy in name only

	strcpy(sceneryModelNameList[i],name);

}


/*

	CModelManager::indexAndSort - Index and sort models by name

*/

void	CModelManager::indexAndSort() {
	int	i,j;

	// Reset index

	for (i = 0; i < sceneryModelPtr; i++) {
		index[i] = i;
	}

	// Sort them

	for (i = 0; i < sceneryModelPtr - 1; i++) {
		for (j = i + 1; j < sceneryModelPtr; j++) {
			if (stricmp(sceneryModelNameList[index[i]],sceneryModelNameList[index[j]]) > 0) {
				int	temp;
				temp = index[i];
				index[i] = index[j];
				index[j] = temp;
			}
		}
	}

}


/*

	CModelManager::cache - Cache all models

*/

void	CModelManager::cache() {
	int	i;

	// Index and sort

	indexAndSort();

	// Cache them in alphabetical order

	for (i = 0; i < sceneryModelPtr; i++) {
		getSceneryModel(sceneryModelNameList[index[i]]);
	}

}

